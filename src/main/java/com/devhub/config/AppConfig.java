package com.devhub.config;

import java.util.HashMap;
import java.util.Map;

/**
 * Configurações persistidas em ~/.devhub/config.json.
 * Campos públicos para o Jackson serializar/desserializar diretamente.
 */
public class AppConfig {

    // ---- Jira Cloud ----
    public String jiraDomain = "";          // ex.: minhaempresa.atlassian.net
    public String jiraEmail = "";
    public String jiraToken = "";

    // ---- Rotina ----
    public double dailyGoalHours = 8.0;
    public int pollingMinutes = 5;

    // ---- Pull requests ----
    public String gitProvider = "GitHub";   // "GitHub" ou "Bitbucket"
    public String gitUser = "";             // login do GitHub
    public String gitToken = "";            // Personal Access Token do GitHub
    public String gitRepos = "";            // GitHub: owner/repo; Bitbucket: workspace/repo_slug (separados por vírgula)
    public boolean includeReviewerPrs = true;
    public String bitbucketEmail = "";      // e-mail da conta Atlassian (Basic auth)
    public String bitbucketToken = "";      // API token com escopos de leitura de PR, repositório e usuário

    // ---- Servidor de build ("GitHub Actions" ou "TeamCity") ----
    public String buildProvider = "GitHub Actions";
    public String buildUrl = "https://api.github.com"; // TeamCity: https://build.ion.dev.br
    public String buildToken = "";          // GitHub: PAT; TeamCity: access token
    public String buildProjects = "";       // GitHub: Nome;owner/repo;arquivo.yml | TeamCity: Nome;buildTypeId[;publicacaoBuildTypeId]

    // ---- Google Calendar ----
    public String googleCredentialsPath = ""; // vazio = ~/.devhub/credentials.json

    // ---- Aparência ----
    public String theme = "escuro";         // id da paleta: escuro, claro, oceano, floresta, ametista, ambar, personalizado
    public String themeSeed = "#2563EB";    // cor-semente (#RRGGBB) usada quando theme = personalizado
    public boolean themeDark = true;        // modo do tema personalizado: true = escuro, false = claro

    // ---- Estado anterior (detecção de mudanças) ----
    public Map<String, String> lastStates = new HashMap<>();

    public AppConfig copy() {
        AppConfig c = new AppConfig();
        c.jiraDomain = jiraDomain;
        c.jiraEmail = jiraEmail;
        c.jiraToken = jiraToken;
        c.dailyGoalHours = dailyGoalHours;
        c.pollingMinutes = pollingMinutes;
        c.gitProvider = gitProvider;
        c.gitUser = gitUser;
        c.gitToken = gitToken;
        c.gitRepos = gitRepos;
        c.includeReviewerPrs = includeReviewerPrs;
        c.bitbucketEmail = bitbucketEmail;
        c.bitbucketToken = bitbucketToken;
        c.buildProvider = buildProvider;
        c.buildUrl = buildUrl;
        c.buildToken = buildToken;
        c.buildProjects = buildProjects;
        c.googleCredentialsPath = googleCredentialsPath;
        c.theme = theme;
        c.themeSeed = themeSeed;
        c.themeDark = themeDark;
        c.lastStates = new HashMap<>(lastStates);
        return c;
    }
}
