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
 * Monitoramento de builds e publicações no TeamCity via REST API (/app/rest).
 * Autenticação: access token do TeamCity (Bearer), criado em My Settings & Tools > Access Tokens.
 *
 * Formato de cada linha de projetos:
 *   Nome;buildTypeId
 *   Nome;buildTypeId;publicacaoBuildTypeId   (opcional: a publicação é a última execução bem-sucedida
 *                                             dessa configuração; o número dela vira a versão publicada)
 *
 * Os IDs são os da configuração de build (ex.: ION_Catalogo_Build), vistos na URL da configuração.
 */
public class TeamCityService implements BuildProvider {

    private record Project(String name, String buildTypeId, String publishBuildTypeId) {
    }

    private final RestClient client;
    private final List<Project> projects;
    private final String projectsError;
    private final boolean configured;

    public TeamCityService(AppConfig cfg) {
        String token = nz(cfg.buildToken).trim();
        String baseUrl = nz(cfg.buildUrl).trim().replaceAll("/+$", "");
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + token);
        headers.put("Accept", "application/json");
        this.client = new RestClient(baseUrl + "/app/rest", headers);

        List<Project> parsed = List.of();
        String error = null;
        try {
            parsed = parseProjects(cfg.buildProjects);
        } catch (ServiceException e) {
            error = e.getMessage();
        }
        this.projects = parsed;
        this.projectsError = error;
        this.configured = !baseUrl.isBlank() && !token.isBlank() && !parsed.isEmpty() && error == null;
    }

    @Override
    public boolean isConfigured() {
        return configured;
    }

    @Override
    public String projectsError() {
        return projectsError;
    }

    @Override
    public String testConnection() {
        if (projectsError != null) {
            throw new ServiceException(projectsError);
        }
        JsonNode server = client.get("/server");
        return "conectado ao TeamCity " + server.path("version").asText();
    }

    @Override
    public List<BuildItem> fetchAll() {
        // Cada projeto é independente: as chamadas por projeto rodam em paralelo (ver ParallelMap).
        return ParallelMap.map(projects, this::fetchOne);
    }

    private BuildItem fetchOne(Project project) {
        {
            JsonNode latest = client.get("/builds?locator=buildType:(id:" + project.buildTypeId() + "),count:1");
            JsonNode build = latest == null ? null : latest.path("build").path(0);

            BuildState state = BuildState.UNKNOWN;
            int runNumber = 0;
            String runUrl = "";
            if (build != null && build.isObject()) {
                state = toState(build.path("state").asText(), build.path("status").asText());
                runNumber = parseNumber(build.path("number").asText());
                runUrl = build.path("webUrl").asText();
            }

            // Build na fila sem execução em andamento: aguardando agente.
            if (state != BuildState.IN_PROGRESS) {
                JsonNode queue = client.get("/buildQueue?locator=buildType:(id:" + project.buildTypeId() + ")");
                if (queue != null && queue.path("count").asInt() > 0) {
                    state = BuildState.QUEUED;
                }
            }

            String releaseTag = null;
            String publishId = project.publishBuildTypeId();
            if (publishId != null) {
                JsonNode published = client.get("/builds?locator=buildType:(id:" + publishId
                        + "),state:finished,status:SUCCESS,count:1");
                JsonNode last = published == null ? null : published.path("build").path(0);
                if (last != null && last.isObject()) {
                    releaseTag = last.path("number").asText();
                }
            }

            return new BuildItem(project.name(), project.buildTypeId(),
                    publishId == null ? "" : publishId, state, runNumber, releaseTag, runUrl);
        }
    }

    /**
     * Lista todas as configurações de build do servidor no formato de projetos ("Projeto · Config;buildTypeId"),
     * ordenadas por nome. Usa /app/rest/buildTypes, que traz também as configurações de subprojetos.
     */
    public List<String> importAllBuildTypes() {
        JsonNode types = client.get("/buildTypes?fields=buildType(id,name,projectName)");
        List<String> lines = new ArrayList<>();
        if (types == null) {
            return lines;
        }
        for (JsonNode type : types.path("buildType")) {
            String id = type.path("id").asText();
            if (id.isBlank()) {
                continue;
            }
            String project = type.path("projectName").asText("");
            String name = type.path("name").asText(id);
            String label = project.isBlank() ? name : project + " · " + name;
            lines.add(label.replace(";", ",") + ";" + id);
        }
        lines.sort(String.CASE_INSENSITIVE_ORDER);
        return lines;
    }

    /** running → em andamento; queued → na fila; finished → sucesso ou falha conforme status. */
    static BuildState toState(String state, String status) {
        return switch (state) {
            case "running" -> BuildState.IN_PROGRESS;
            case "queued" -> BuildState.QUEUED;
            case "finished" -> "SUCCESS".equals(status) ? BuildState.SUCCESS : BuildState.FAILURE;
            default -> BuildState.UNKNOWN;
        };
    }

    static List<Project> parseProjects(String text) {
        List<Project> result = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return result;
        }
        for (String line : text.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            String[] parts = line.split(";");
            if (parts.length < 2 || parts.length > 3 || parts[0].isBlank() || parts[1].isBlank()) {
                throw new ServiceException("Linha inválida em projetos do TeamCity: \"" + line
                        + "\". Use: Nome;buildTypeId ou Nome;buildTypeId;publicacaoBuildTypeId");
            }
            String publish = parts.length == 3 && !parts[2].isBlank() ? parts[2].trim() : null;
            result.add(new Project(parts[0].trim(), parts[1].trim(), publish));
        }
        return result;
    }

    private static int parseNumber(String number) {
        try {
            return Integer.parseInt(number.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String nz(String value) {
        return value == null ? "" : value;
    }
}
