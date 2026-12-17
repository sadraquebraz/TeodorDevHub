package com.devhub.service;

import com.devhub.config.AppConfig;
import com.devhub.model.Models.BuildItem;
import com.devhub.model.Models.BuildState;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Monitoramento de builds e publicações via GitHub Actions.
 * - Geração: última execução do workflow configurado (fila / em andamento / sucesso / falha).
 * - Publicação: existência de release "latest" no repositório (tag publicada).
 *
 * Formato de cada linha de projetos: Nome;owner/repo;arquivo-do-workflow.yml
 */
public class BuildService implements BuildProvider {

    public record BuildProject(String name, String repo, String workflow) {
    }

    private final RestClient client;
    private final List<BuildProject> projects;
    private final String projectsError;
    private final boolean configured;

    public BuildService(AppConfig cfg) {
        String token = cfg.buildToken == null ? "" : cfg.buildToken;
        String baseUrl = (cfg.buildUrl == null || cfg.buildUrl.isBlank()) ? "https://api.github.com" : cfg.buildUrl.trim();
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + token);
        headers.put("Accept", "application/vnd.github+json");
        headers.put("X-GitHub-Api-Version", "2022-11-28");
        this.client = new RestClient(baseUrl, headers);

        List<BuildProject> parsed = List.of();
        String error = null;
        try {
            parsed = parseProjects(cfg.buildProjects);
        } catch (ServiceException e) {
            error = e.getMessage();
        }
        this.projects = parsed;
        this.projectsError = error;
        this.configured = !token.isBlank() && !parsed.isEmpty() && error == null;
    }

    @Override
    public boolean isConfigured() {
        return configured;
    }

    /** Valida a configuração de projetos e o token chamando /user. Retorna o login autenticado. */
    @Override
    public String testConnection() {
        if (projectsError != null) {
            throw new ServiceException(projectsError);
        }
        return "conectado como " + client.get("/user").path("login").asText();
    }

    /** Erro de formato da lista de projetos, para exibir no painel (null se válida). */
    @Override
    public String projectsError() {
        return projectsError;
    }

    @Override
    public List<BuildItem> fetchAll() {
        // Cada projeto é independente: as chamadas por projeto rodam em paralelo (ver ParallelMap).
        return ParallelMap.map(projects, this::fetchOne);
    }

    private BuildItem fetchOne(BuildProject project) {
        {
            JsonNode runs = client.get("/repos/" + project.repo() + "/actions/workflows/"
                    + project.workflow() + "/runs?per_page=1");
            JsonNode run = runs == null ? null : runs.path("workflow_runs").path(0);

            BuildState state = BuildState.UNKNOWN;
            int runNumber = 0;
            String runUrl = "";
            if (run != null && run.isObject()) {
                state = toState(run.path("status").asText(), run.path("conclusion").asText());
                runNumber = run.path("run_number").asInt();
                runUrl = run.path("html_url").asText();
            }

            JsonNode release = client.get("/repos/" + project.repo() + "/releases/latest");
            String releaseTag = release == null ? null : release.path("tag_name").asText(null);

            return new BuildItem(project.name(), project.repo(), project.workflow(), state, runNumber, releaseTag, runUrl);
        }
    }

    static BuildState toState(String status, String conclusion) {
        return switch (status) {
            case "in_progress" -> BuildState.IN_PROGRESS;
            case "queued", "waiting", "requested", "pending" -> BuildState.QUEUED;
            case "completed" -> "success".equals(conclusion) ? BuildState.SUCCESS : BuildState.FAILURE;
            default -> BuildState.UNKNOWN;
        };
    }

    static List<BuildProject> parseProjects(String text) {
        List<BuildProject> result = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return result;
        }
        for (String line : text.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            String[] parts = line.split(";");
            if (parts.length < 3 || parts[0].isBlank() || parts[1].isBlank() || parts[2].isBlank()) {
                throw new ServiceException("Linha inválida em projetos de build: \"" + line
                        + "\". Use: Nome;owner/repo;workflow.yml");
            }
            result.add(new BuildProject(parts[0].trim(), parts[1].trim(), parts[2].trim()));
        }
        return result;
    }
}
