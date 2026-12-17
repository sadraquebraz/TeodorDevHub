package com.devhub.service;

import com.devhub.config.AppConfig;
import com.devhub.model.Models.CiStatus;
import com.devhub.model.Models.CommitInfo;
import com.devhub.model.Models.PrStatus;
import com.devhub.model.Models.PullRequestItem;
import com.devhub.model.Models.ReplyStatus;
import com.fasterxml.jackson.databind.JsonNode;

import java.net.URLEncoder;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Integração com o Bitbucket Cloud REST API 2.0.
 * Autenticação: Basic (e-mail da conta Atlassian + API token).
 *
 * Campo "Repositórios" aceita dois formatos, que podem ser misturados:
 *   - {@code workspace}           → todos os meus PRs abertos em TODOS os repositórios do workspace
 *                                   (endpoint /workspaces/{ws}/pullrequests/{usuario}, uma chamada por página)
 *   - {@code workspace/repo_slug} → PRs abertos de um repositório específico (meus e, se habilitado,
 *                                   onde sou revisor)
 *
 * A listagem não traz reviewers/participants; por isso cada PR é consultado individualmente, o que
 * traz esses campos. Não há detecção de conflito de merge.
 */
public class BitbucketService implements PullRequestProvider {

    private static final String API = "https://api.bitbucket.org/2.0";
    private static final int PAGE_LEN = 50;
    private static final int MAX_PAGES = 20;

    private final RestClient client;
    private final List<String> workspaces;
    private final List<String> repos;
    private final boolean includeReviewer;
    private final boolean configured;
    private volatile String myUuid;

    public BitbucketService(AppConfig cfg) {
        String email = nz(cfg.bitbucketEmail).trim();
        String token = nz(cfg.bitbucketToken).trim();
        String auth = "Basic " + Base64.getEncoder()
                .encodeToString((email + ":" + token).getBytes(StandardCharsets.UTF_8));
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", auth);
        headers.put("Accept", "application/json");
        this.client = new RestClient(API, headers);

        List<String> entries = GitHubService.parseRepos(cfg.gitRepos);
        this.workspaces = entries.stream().filter(e -> !e.contains("/")).toList();
        this.repos = entries.stream().filter(e -> e.contains("/")).toList();
        this.includeReviewer = cfg.includeReviewerPrs;
        this.configured = !email.isBlank() && !token.isBlank() && !(workspaces.isEmpty() && repos.isEmpty());
    }

    @Override
    public boolean isConfigured() {
        return configured;
    }

    @Override
    public String testConnection() {
        JsonNode me = client.get("/user");
        myUuid = me.path("uuid").asText();
        return "conectado como " + me.path("display_name").asText();
    }

    @Override
    public List<PullRequestItem> fetchOpenPullRequests() {
        String me = myUuid();
        List<PullRequestItem> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        // 1) Meus PRs abertos em todos os repositórios dos workspaces configurados.
        for (String workspace : workspaces) {
            String path = "/workspaces/" + workspace + "/pullrequests/" + URLEncoder.encode(me, StandardCharsets.UTF_8)
                    + "?state=OPEN&pagelen=" + PAGE_LEN;
            for (JsonNode summary : pages(path)) {
                String repo = summary.path("destination").path("repository").path("full_name").asText();
                int id = summary.path("id").asInt();
                if (!repo.isBlank() && seen.add(repo + "#" + id)) {
                    addIfRelevant(result, repo, id, me);
                }
            }
        }

        // 2) Repositórios específicos: meus PRs e, se habilitado, revisões solicitadas a mim.
        for (String repo : repos) {
            for (JsonNode summary : pages("/repositories/" + repo + "/pullrequests?state=OPEN&pagelen=" + PAGE_LEN)) {
                int id = summary.path("id").asInt();
                if (seen.add(repo + "#" + id)) {
                    addIfRelevant(result, repo, id, me);
                }
            }
        }
        return result;
    }

    @Override
    public PrStatus closedState(String repo, int number) {
        JsonNode pr = client.get("/repositories/" + repo + "/pullrequests/" + number);
        if (pr == null) {
            return PrStatus.CLOSED;
        }
        return "MERGED".equals(pr.path("state").asText()) ? PrStatus.MERGED : PrStatus.CLOSED;
    }

    /** Consulta o detalhe do PR (traz reviewers e participants) e o inclui se for meu ou se sou revisor. */
    private void addIfRelevant(List<PullRequestItem> result, String repo, int id, String me) {
        JsonNode pr = client.get("/repositories/" + repo + "/pullrequests/" + id);
        if (pr == null) {
            return;
        }
        boolean mine = me.equals(pr.path("author").path("uuid").asText());
        boolean reviewing = includeReviewer && containsUuid(pr.path("reviewers"), me);
        if (!mine && !reviewing) {
            return;
        }
        String commitHash = pr.path("source").path("commit").path("hash").asText();
        CommitInfo lastCommit = lastCommit(repo, commitHash);
        ReviewInfo review = reviewStatus(pr.path("participants"), lastCommit);
        result.add(new PullRequestItem(
                repo,
                id,
                pr.path("title").asText(),
                pr.path("source").path("branch").path("name").asText(),
                pr.path("author").path("display_name").asText(),
                review.status(),
                ciStatus(repo, commitHash),
                pr.path("links").path("html").path("href").asText(),
                lastCommit,
                review.requestedBy(),
                // Só busca as threads quando há alteração pedida: é o único caso que a coluna acompanha,
                // e evita uma chamada extra por PR em cada ciclo.
                review.status() == PrStatus.CHANGES_REQUESTED || review.status() == PrStatus.UPDATED
                        ? replyStatus(repo, id, pr.path("author").path("uuid").asText(""))
                        : ReplyStatus.NONE));
    }

    /** Threads de comentários do PR: pedidos de alteração de revisores sem resposta do autor. */
    private ReplyStatus replyStatus(String repo, int id, String authorUuid) {
        List<ReplyTracker.Comment> comments = new ArrayList<>();
        for (JsonNode c : pages("/repositories/" + repo + "/pullrequests/" + id + "/comments?pagelen=100")) {
            if (c.path("deleted").asBoolean()) {
                continue;
            }
            Instant at = CommitInfo.parse(c.path("created_on").asText(""));
            if (at == null) {
                continue;
            }
            comments.add(new ReplyTracker.Comment(
                    c.path("id").asLong(),
                    c.path("parent").path("id").asLong(0),
                    c.path("user").path("uuid").asText(""),
                    c.path("user").path("display_name").asText("revisor"),
                    at,
                    c.path("content").path("raw").asText("")));
        }
        return ReplyTracker.analyze(comments, authorUuid);
    }

    /** Data do commit de head do PR e quem o fez (usuário vinculado, ou o nome gravado no commit). */
    private CommitInfo lastCommit(String repo, String commitHash) {
        if (commitHash == null || commitHash.isBlank()) {
            return CommitInfo.NONE;
        }
        JsonNode commit = client.get("/repositories/" + repo + "/commit/" + commitHash);
        if (commit == null) {
            return CommitInfo.NONE;
        }
        JsonNode author = commit.path("author");
        String name = author.path("user").path("display_name").asText("");
        if (name.isBlank()) {
            // author.raw vem como "Nome <email>"; fica só o nome.
            name = author.path("raw").asText("").replaceAll("\\s*<.*>$", "");
        }
        return new CommitInfo(CommitInfo.parse(commit.path("date").asText("")), name);
    }

    /** Percorre as páginas seguindo o link "next" (sem montar URLs manualmente). */
    private List<JsonNode> pages(String firstPath) {
        List<JsonNode> values = new ArrayList<>();
        String path = firstPath;
        for (int i = 0; i < MAX_PAGES && path != null; i++) {
            JsonNode page = client.get(path);
            if (page == null) {
                break;
            }
            page.path("values").forEach(values::add);
            String next = page.path("next").asText(null);
            path = (next != null && next.startsWith(API)) ? next.substring(API.length()) : null;
        }
        return values;
    }

    /** Resultado da análise de participantes: status do PR e os revisores que pediram alterações. */
    private record ReviewInfo(PrStatus status, String requestedBy) {
    }

    /**
     * Consolida aprovações e pedidos de alteração dos participantes do PR.
     * O Bitbucket mantém "changes_requested" até o revisor reavaliar, mesmo com commits novos;
     * por isso, se o commit de head for posterior ao pedido, o status vira UPDATED.
     */
    static ReviewInfo reviewStatus(JsonNode participants, CommitInfo lastCommit) {
        List<String> requesters = new ArrayList<>();
        Instant requestedAt = null;
        boolean approved = false;
        for (JsonNode participant : participants) {
            if ("changes_requested".equals(participant.path("state").asText())) {
                requesters.add(participant.path("user").path("display_name").asText("revisor"));
                Instant at = CommitInfo.parse(participant.path("participated_on").asText(""));
                if (at != null && (requestedAt == null || at.isAfter(requestedAt))) {
                    requestedAt = at;
                }
            } else if (participant.path("approved").asBoolean()) {
                approved = true;
            }
        }
        if (!requesters.isEmpty()) {
            boolean respondedWithCommit = requestedAt != null && lastCommit.at() != null
                    && lastCommit.at().isAfter(requestedAt);
            return new ReviewInfo(respondedWithCommit ? PrStatus.UPDATED : PrStatus.CHANGES_REQUESTED,
                    String.join(", ", requesters));
        }
        return new ReviewInfo(approved ? PrStatus.APPROVED : PrStatus.OPEN, "");
    }

    /**
     * Status de build do commit. Considera apenas o último status de cada chave (key),
     * pelo campo updated_on, para não confundir uma reexecução corrigida com a falha anterior.
     */
    private CiStatus ciStatus(String repo, String commitHash) {
        if (commitHash == null || commitHash.isBlank()) {
            return CiStatus.UNKNOWN;
        }
        JsonNode statuses = client.get("/repositories/" + repo + "/commit/" + commitHash + "/statuses?pagelen=100");
        if (statuses == null || statuses.path("values").size() == 0) {
            return CiStatus.UNKNOWN;
        }
        Map<String, JsonNode> latestByKey = new HashMap<>();
        for (JsonNode status : statuses.path("values")) {
            String key = status.path("key").asText(status.path("name").asText());
            JsonNode current = latestByKey.get(key);
            if (current == null || status.path("updated_on").asText().compareTo(current.path("updated_on").asText()) > 0) {
                latestByKey.put(key, status);
            }
        }
        boolean failed = false;
        boolean pending = false;
        boolean success = false;
        for (JsonNode status : latestByKey.values()) {
            switch (status.path("state").asText()) {
                case "FAILED" -> failed = true;
                case "INPROGRESS" -> pending = true;
                case "SUCCESSFUL" -> success = true;
                default -> { }
            }
        }
        if (failed) {
            return CiStatus.FAILURE;
        }
        if (pending) {
            return CiStatus.PENDING;
        }
        return success ? CiStatus.SUCCESS : CiStatus.UNKNOWN;
    }

    private String myUuid() {
        if (myUuid == null) {
            myUuid = client.get("/user").path("uuid").asText();
        }
        return myUuid;
    }

    private static boolean containsUuid(JsonNode users, String uuid) {
        for (JsonNode user : users) {
            if (uuid.equals(user.path("uuid").asText())) {
                return true;
            }
        }
        return false;
    }

    private static String nz(String value) {
        return value == null ? "" : value;
    }
}
