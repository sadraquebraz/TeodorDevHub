package com.devhub.service;

import com.devhub.config.AppConfig;
import com.devhub.model.Models.IssueRef;
import com.devhub.model.Models.TaskItem;
import com.devhub.model.Models.TodayWork;
import com.devhub.model.Models.WorkRequest;
import com.fasterxml.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Integração com o Jira Cloud REST API v3.
 * Autenticação: Basic (e-mail + API token).
 *
 * Tokens criados com escopos só funcionam pelo gateway da Atlassian
 * (https://api.atlassian.com/ex/jira/{cloudId}). Por isso a chamada é feita primeiro no site
 * e, se der 401, repetida pelo gateway; quando o gateway funciona, ele passa a ser usado.
 */
public class JiraService {

    private static final Pattern ISSUE_KEY = Pattern.compile("^[A-Za-z][A-Za-z0-9]+-\\d+$");
    /** Formato de "started" aceito pelo Jira, ex.: 2026-12-16T09:00:00.000-0300. */
    private static final DateTimeFormatter JIRA_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSxx");

    private final String host;
    private final Map<String, String> headers;
    private final boolean configured;
    private final RestClient site;
    private volatile RestClient gateway;
    private volatile boolean useGateway;
    private volatile String accountId;

    public JiraService(AppConfig cfg) {
        this.host = normalizeHost(cfg.jiraDomain);
        this.configured = !isBlank(host) && !isBlank(cfg.jiraEmail) && !isBlank(cfg.jiraToken);
        String credentials = (cfg.jiraEmail == null ? "" : cfg.jiraEmail) + ":" + (cfg.jiraToken == null ? "" : cfg.jiraToken);
        String auth = "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
        this.headers = new HashMap<>();
        headers.put("Authorization", auth);
        headers.put("Accept", "application/json");
        this.site = new RestClient("https://" + host, headers);
    }

    public boolean isConfigured() {
        return configured;
    }

    /** Valida credenciais chamando /myself. Retorna o nome exibido do usuário. */
    public String testConnection() {
        JsonNode me = call(c -> c.get("/rest/api/3/myself"));
        accountId = me.path("accountId").asText();
        return me.path("displayName").asText();
    }

    /** Minhas tarefas abertas (assignee = currentUser, status não concluído), com horas lançadas hoje. */
    public List<TaskItem> myOpenTasks(Map<String, Long> secondsByKey) {
        JsonNode result = searchJql("assignee = currentUser() AND statusCategory != Done ORDER BY updated DESC",
                List.of("summary", "status"));
        List<TaskItem> tasks = new ArrayList<>();
        for (JsonNode issue : result.path("issues")) {
            String key = issue.path("key").asText();
            JsonNode fields = issue.path("fields");
            tasks.add(new TaskItem(
                    key,
                    fields.path("summary").asText(),
                    fields.path("status").path("name").asText(),
                    secondsByKey.getOrDefault(key, 0L)));
        }
        return tasks;
    }

    /**
     * Soma as horas que EU lancei hoje em qualquer tarefa (inclusive de terceiros).
     * Usa JQL para achar as issues tocadas hoje e depois lê os worklogs de cada uma.
     */
    public TodayWork todayWork() {
        String me = myAccountId();
        String today = LocalDate.now().toString();
        JsonNode touched = searchJql("worklogAuthor = currentUser() AND worklogDate >= startOfDay()", List.of("summary"));

        Map<String, Long> secondsByKey = new HashMap<>();
        long total = 0;
        for (JsonNode issue : touched.path("issues")) {
            String key = issue.path("key").asText();
            JsonNode worklogs = call(c -> c.get("/rest/api/3/issue/" + key + "/worklog?maxResults=5000"));
            if (worklogs == null) {
                continue;
            }
            long seconds = 0;
            for (JsonNode worklog : worklogs.path("worklogs")) {
                boolean mine = me.equals(worklog.path("author").path("accountId").asText());
                boolean isToday = worklog.path("started").asText().startsWith(today);
                if (mine && isToday) {
                    seconds += worklog.path("timeSpentSeconds").asLong();
                }
            }
            if (seconds > 0) {
                secondsByKey.put(key, seconds);
                total += seconds;
            }
        }
        return new TodayWork(total, secondsByKey);
    }

    /** Busca por chave exata (PROJ-123) ou por texto livre. */
    public List<IssueRef> search(String term) {
        String text = term == null ? "" : term.trim();
        if (text.isEmpty()) {
            throw new ServiceException("Informe a chave (ex.: PROJ-123) ou um texto para buscar.");
        }
        String jql = ISSUE_KEY.matcher(text).matches()
                ? "key = \"" + text.toUpperCase() + "\""
                : "text ~ \"" + text.replace("\"", "\\\"") + "\" ORDER BY updated DESC";

        JsonNode result = searchJql(jql, List.of("summary", "status", "assignee"));
        List<IssueRef> refs = new ArrayList<>();
        for (JsonNode issue : result.path("issues")) {
            JsonNode fields = issue.path("fields");
            JsonNode assigneeNode = fields.path("assignee");
            String assignee = assigneeNode.isObject() ? assigneeNode.path("displayName").asText() : null;
            refs.add(new IssueRef(
                    issue.path("key").asText(),
                    fields.path("summary").asText(),
                    fields.path("status").path("name").asText(),
                    assignee));
        }
        return refs;
    }

    /** Lança worklog com o tempo informado, iniciando agora. Não altera o responsável da tarefa. */
    public void logWork(WorkRequest request) {
        Map<String, Object> body = new HashMap<>();
        body.put("timeSpentSeconds", request.seconds());
        body.put("started", ZonedDateTime.now().format(JIRA_DATE));
        if (request.description() != null && !request.description().isBlank()) {
            body.put("comment", adf(request.description()));
        }
        call(c -> c.post("/rest/api/3/issue/" + request.key() + "/worklog", body));
    }

    /** Atribui a tarefa existente ao usuário autenticado. */
    public void assignToMe(String key) {
        Map<String, Object> body = Map.of("accountId", myAccountId());
        call(c -> {
            c.put("/rest/api/3/issue/" + key + "/assignee", body);
            return null;
        });
    }

    /** Cria uma nova tarefa no projeto já atribuída ao usuário. Retorna a chave criada. */
    public String createTask(String projectKey, String issueType, String summary) {
        Map<String, Object> fields = Map.of(
                "project", Map.of("key", projectKey.trim().toUpperCase()),
                "summary", summary.trim(),
                "issuetype", Map.of("name", issueType.isBlank() ? "Tarefa" : issueType.trim()),
                "assignee", Map.of("accountId", myAccountId()));
        Map<String, Object> body = Map.of("fields", fields);
        JsonNode created = call(c -> c.post("/rest/api/3/issue", body));
        return created.path("key").asText();
    }

    private String myAccountId() {
        if (accountId == null) {
            accountId = call(c -> c.get("/rest/api/3/myself")).path("accountId").asText();
        }
        return accountId;
    }

    /** Usa o endpoint atual /search/jql (o antigo /search foi descontinuado). Limite de 100 itens por consulta. */
    private JsonNode searchJql(String jql, List<String> fields) {
        Map<String, Object> body = Map.of("jql", jql, "maxResults", 100, "fields", fields);
        return call(c -> c.post("/rest/api/3/search/jql", body));
    }

    /**
     * Executa a operação no site; se der 401, repete pelo gateway da Atlassian (tokens com escopo).
     * Depois do primeiro sucesso pelo gateway, ele é usado nas chamadas seguintes.
     */
    private <T> T call(Function<RestClient, T> operation) {
        if (useGateway) {
            return operation.apply(gateway());
        }
        try {
            return operation.apply(site);
        } catch (ServiceException e) {
            if (!isUnauthorized(e)) {
                throw e;
            }
            try {
                T result = operation.apply(gateway());
                useGateway = true;
                return result;
            } catch (ServiceException second) {
                if (isUnauthorized(second)) {
                    throw new ServiceException("Jira recusou as credenciais (HTTP 401). Confira o e-mail e o API token. "
                            + "Se o token foi criado com escopos, ele precisa de read:jira-work, write:jira-work e read:jira-user.", second);
                }
                throw second;
            }
        }
    }

    /** Resolve o cloudId do site (endpoint público) e monta o cliente do gateway. */
    private RestClient gateway() {
        if (gateway == null) {
            RestClient tenant = new RestClient("https://" + host, Map.of("Accept", "application/json"));
            String cloudId = tenant.get("/_edge/tenant_info").path("cloudId").asText();
            if (cloudId.isBlank()) {
                throw new ServiceException("Não foi possível obter o cloudId do site " + host + ".");
            }
            gateway = new RestClient("https://api.atlassian.com/ex/jira/" + cloudId, headers);
        }
        return gateway;
    }

    private static boolean isUnauthorized(ServiceException e) {
        return e.getMessage() != null && e.getMessage().contains("HTTP 401");
    }

    /** Converte texto simples para Atlassian Document Format (ADF). */
    static Map<String, Object> adf(String text) {
        return Map.of(
                "type", "doc",
                "version", 1,
                "content", List.of(Map.of(
                        "type", "paragraph",
                        "content", List.of(Map.of("type", "text", "text", text)))));
    }

    private static String normalizeHost(String domain) {
        if (domain == null) {
            return "";
        }
        return domain.trim().replaceFirst("^https?://", "").replaceAll("/+$", "");
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
