package com.devhub.service;

import com.devhub.config.AppConfig;
import com.devhub.model.Models.CiStatus;
import com.devhub.model.Models.CommitInfo;
import com.devhub.model.Models.PrStatus;
import com.devhub.model.Models.PullRequestItem;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Integração com o GitHub REST API (Personal Access Token).
 * Lista PRs abertos dos repositórios configurados criados por mim (ou com revisão solicitada a mim).
 */
public class GitHubService implements PullRequestProvider {

    private static final String API = "https://api.github.com";
    private static final Set<String> CI_OK = Set.of("success", "skipped", "neutral");

    /** Resultado da análise de revisões: status do PR e os revisores que pediram alterações. */
    private record ReviewInfo(PrStatus status, String requestedBy) {
    }

    private final RestClient client;
    private final String user;
    private final List<String> repos;
    private final boolean includeReviewer;
    private final boolean configured;

    public GitHubService(AppConfig cfg) {
        String token = nullToEmpty(cfg.gitToken);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + token);
        headers.put("Accept", "application/vnd.github+json");
        headers.put("X-GitHub-Api-Version", "2022-11-28");
        this.client = new RestClient(API, headers);
        this.user = nullToEmpty(cfg.gitUser).trim();
        this.repos = parseRepos(cfg.gitRepos);
        this.includeReviewer = cfg.includeReviewerPrs;
        this.configured = !token.isBlank() && !user.isBlank() && !repos.isEmpty();
    }

    public boolean isConfigured() {
        return configured;
    }

    /** Valida o token chamando /user. Retorna o login autenticado. */
    public String testConnection() {
        return client.get("/user").path("login").asText();
    }

    /** PRs abertos criados por mim, ou onde tenho revisão solicitada (se habilitado). */
    public List<PullRequestItem> fetchOpenPullRequests() {
        List<PullRequestItem> result = new ArrayList<>();
        for (String repo : repos) {
            JsonNode prs = client.get("/repos/" + repo + "/pulls?state=open&per_page=50");
            if (prs == null) {
                continue;
            }
            for (JsonNode pr : prs) {
                String author = pr.path("user").path("login").asText();
                boolean mine = author.equalsIgnoreCase(user);
                boolean reviewing = includeReviewer && containsLogin(pr.path("requested_reviewers"), user);
                if (!mine && !reviewing) {
                    continue;
                }
                int number = pr.path("number").asInt();
                JsonNode detail = client.get("/repos/" + repo + "/pulls/" + number);
                String mergeable = detail == null ? "" : detail.path("mergeable_state").asText();
                String sha = pr.path("head").path("sha").asText();
                CommitInfo lastCommit = lastCommit(repo, sha);
                ReviewInfo review = reviewStatus(repo, number, mergeable, lastCommit);

                result.add(new PullRequestItem(
                        repo,
                        number,
                        pr.path("title").asText(),
                        pr.path("head").path("ref").asText(),
                        author,
                        review.status(),
                        ciStatus(repo, sha),
                        pr.path("html_url").asText(),
                        lastCommit,
                        review.requestedBy(),
                        // Threads de comentários ainda não são lidas no GitHub (só no Bitbucket).
                        com.devhub.model.Models.ReplyStatus.NONE));
            }
        }
        return result;
    }

    /** Estado final de um PR que deixou de estar aberto: MERGED ou CLOSED. */
    public PrStatus closedState(String repo, int number) {
        JsonNode pr = client.get("/repos/" + repo + "/pulls/" + number);
        if (pr == null) {
            return PrStatus.CLOSED;
        }
        return pr.path("merged").asBoolean() ? PrStatus.MERGED : PrStatus.CLOSED;
    }

    /**
     * Consolida as revisões considerando o último estado de cada revisor.
     * Alterações solicitadas viram UPDATED quando há commit mais novo que o último pedido:
     * o autor já respondeu com código e o revisor ainda não reavaliou.
     */
    private ReviewInfo reviewStatus(String repo, int number, String mergeableState, CommitInfo lastCommit) {
        if ("dirty".equals(mergeableState)) {
            return new ReviewInfo(PrStatus.CONFLICT, "");
        }
        JsonNode reviews = client.get("/repos/" + repo + "/pulls/" + number + "/reviews?per_page=100");
        // A lista vem em ordem cronológica: guarda a última revisão de cada revisor.
        Map<String, JsonNode> latestByReviewer = new LinkedHashMap<>();
        if (reviews != null) {
            for (JsonNode review : reviews) {
                String state = review.path("state").asText();
                String reviewer = review.path("user").path("login").asText();
                if ("DISMISSED".equals(state)) {
                    latestByReviewer.remove(reviewer);
                } else if ("APPROVED".equals(state) || "CHANGES_REQUESTED".equals(state)) {
                    latestByReviewer.put(reviewer, review);
                }
            }
        }

        List<String> requesters = new ArrayList<>();
        Instant requestedAt = null;
        boolean approved = false;
        for (Map.Entry<String, JsonNode> entry : latestByReviewer.entrySet()) {
            JsonNode review = entry.getValue();
            if ("CHANGES_REQUESTED".equals(review.path("state").asText())) {
                requesters.add(entry.getKey());
                Instant at = CommitInfo.parse(review.path("submitted_at").asText(""));
                if (at != null && (requestedAt == null || at.isAfter(requestedAt))) {
                    requestedAt = at;
                }
            } else {
                approved = true;
            }
        }

        String by = String.join(", ", requesters);
        if (!requesters.isEmpty()) {
            boolean respondedWithCommit = requestedAt != null && lastCommit.at() != null
                    && lastCommit.at().isAfter(requestedAt);
            return new ReviewInfo(respondedWithCommit ? PrStatus.UPDATED : PrStatus.CHANGES_REQUESTED, by);
        }
        return new ReviewInfo(approved ? PrStatus.APPROVED : PrStatus.OPEN, "");
    }

    /** Consolida o status dos check-runs do commit de head do PR (é o "CI" exibido na tela). */
    private CiStatus ciStatus(String repo, String sha) {
        if (sha == null || sha.isBlank()) {
            return CiStatus.UNKNOWN;
        }
        JsonNode runs = client.get("/repos/" + repo + "/commits/" + sha + "/check-runs?per_page=100");
        if (runs == null || runs.path("total_count").asInt() == 0) {
            return CiStatus.UNKNOWN;
        }
        boolean pending = false;
        boolean failed = false;
        for (JsonNode run : runs.path("check_runs")) {
            if (!"completed".equals(run.path("status").asText())) {
                pending = true;
            } else if (!CI_OK.contains(run.path("conclusion").asText())) {
                failed = true;
            }
        }
        if (failed) {
            return CiStatus.FAILURE;
        }
        return pending ? CiStatus.PENDING : CiStatus.SUCCESS;
    }

    /** Data do commit de head e quem o fez (login do GitHub; se não houver conta vinculada, o nome do commit). */
    private CommitInfo lastCommit(String repo, String sha) {
        if (sha == null || sha.isBlank()) {
            return CommitInfo.NONE;
        }
        JsonNode commit = client.get("/repos/" + repo + "/commits/" + sha);
        if (commit == null) {
            return CommitInfo.NONE;
        }
        String login = commit.path("author").path("login").asText("");
        String who = login.isBlank() ? commit.path("commit").path("author").path("name").asText("") : login;
        return new CommitInfo(CommitInfo.parse(commit.path("commit").path("author").path("date").asText("")), who);
    }

    private static boolean containsLogin(JsonNode users, String login) {
        for (JsonNode u : users) {
            if (login.equalsIgnoreCase(u.path("login").asText())) {
                return true;
            }
        }
        return false;
    }

    static List<String> parseRepos(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return Arrays.stream(text.split("[,\\s]+"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
