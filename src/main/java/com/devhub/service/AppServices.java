package com.devhub.service;

import com.devhub.config.AppConfig;
import com.devhub.config.ConfigStore;
import com.devhub.notification.NotificationService;

/**
 * Composição das integrações e do monitor. Ponto único de acesso para a UI.
 * Ao salvar as configurações, os serviços são recriados e o monitor reiniciado.
 */
public final class AppServices {

    private final ConfigStore store;
    private final NotificationService notifications;
    private final MonitorService monitor;

    private volatile AppConfig config;
    private volatile JiraService jira;
    private volatile PullRequestProvider pullRequests;
    private volatile BuildProvider build;
    private volatile GoogleCalendarService calendar;

    public AppServices(ConfigStore store, AppConfig config, NotificationService notifications) {
        this.store = store;
        this.notifications = notifications;
        this.config = config;
        rebuild();
        this.monitor = new MonitorService(this, notifications);
    }

    private void rebuild() {
        jira = new JiraService(config);
        pullRequests = createPullRequestProvider(config);
        build = createBuildProvider(config);
        calendar = new GoogleCalendarService(config);
    }

    /** Escolhe o servidor de build conforme a configuração ("GitHub Actions" por padrão). */
    public static BuildProvider createBuildProvider(AppConfig config) {
        return "TeamCity".equalsIgnoreCase(config.buildProvider)
                ? new TeamCityService(config)
                : new BuildService(config);
    }

    /** Escolhe o provedor de PRs conforme a configuração ("GitHub" por padrão). */
    public static PullRequestProvider createPullRequestProvider(AppConfig config) {
        return "Bitbucket".equalsIgnoreCase(config.gitProvider)
                ? new BitbucketService(config)
                : new GitHubService(config);
    }

    /** Persiste as novas configurações, aplica-as e reinicia o monitoramento. */
    public synchronized void saveAndApply(AppConfig updated) {
        updated.lastStates = config.lastStates;
        this.config = updated;
        store.save(updated);
        rebuild();
        monitor.restart();
    }

    /** Grava apenas o estado de detecção de mudanças (chamado pelo monitor). Nunca regrava as configurações. */
    public void persistState() {
        store.saveLastStates(config.lastStates);
    }

    /** Grava só o tema escolhido na bandeja, sem regravar as demais configurações. */
    public void persistTheme(String themeId) {
        config.theme = themeId;
        store.saveField("theme", themeId);
    }

    public void shutdown() {
        monitor.stop();
        notifications.dispose();
    }

    public AppConfig config() {
        return config;
    }

    public JiraService jira() {
        return jira;
    }

    public PullRequestProvider pullRequests() {
        return pullRequests;
    }

    public BuildProvider build() {
        return build;
    }

    public GoogleCalendarService calendar() {
        return calendar;
    }

    public MonitorService monitor() {
        return monitor;
    }

    public NotificationService notifications() {
        return notifications;
    }
}
