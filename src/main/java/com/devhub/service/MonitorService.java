package com.devhub.service;

import com.devhub.config.AppConfig;
import com.devhub.model.Models.AgendaEvent;
import com.devhub.model.Models.BuildItem;
import com.devhub.model.Models.BuildState;
import com.devhub.model.Models.CiStatus;
import com.devhub.model.Models.DashboardSnapshot;
import com.devhub.model.Models.PrStatus;
import com.devhub.model.Models.PullRequestItem;
import com.devhub.model.Models.TaskItem;
import com.devhub.model.Models.TodayWork;
import com.devhub.notification.NotificationService;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Polling em background (ScheduledExecutorService, thread única) de Jira, PRs, builds e agenda.
 * Compara com o estado anterior salvo em config.lastStates e dispara notificações nativas nas mudanças.
 * Os listeners recebem o snapshot fora da thread de UI: a UI deve usar Platform.runLater.
 */
public final class MonitorService {

    public interface Listener {
        void onSnapshot(DashboardSnapshot snapshot);
    }

    /** Passo da carga de uma fonte. state: loading | ok | error | unconfigured. fraction: progresso total, 0..1. */
    public record LoadStep(String source, String state, double fraction) {
    }

    public interface StepListener {
        void onStep(LoadStep step);
    }

    private static final String PR_PREFIX = "pr:";
    private static final String CI_PREFIX = "ci:";
    private static final String BUILD_PREFIX = "build:";
    private static final String RELEASE_PREFIX = "release:";

    private final AppServices services;
    private final NotificationService notifications;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final List<StepListener> stepListeners = new CopyOnWriteArrayList<>();
    private ScheduledExecutorService executor;
    private volatile DashboardSnapshot last;

    public MonitorService(AppServices services, NotificationService notifications) {
        this.services = services;
        this.notifications = notifications;
    }

    public void addListener(Listener listener) {
        listeners.add(listener);
    }

    public void addStepListener(StepListener listener) {
        stepListeners.add(listener);
    }

    private void report(String source, String state, double fraction) {
        LoadStep step = new LoadStep(source, state, fraction);
        for (StepListener listener : stepListeners) {
            listener.onStep(step);
        }
        // Tempo de cada fonte: do "loading" até o estado final.
        long now = System.nanoTime();
        if ("loading".equals(state)) {
            lapStart = now;
        } else {
            System.err.printf("[DevHub]   %s: %.1fs (%s)%n", source, (now - lapStart) / 1e9, state);
        }
    }

    private long lapStart = System.nanoTime();

    /** Estado final de uma fonte: erro se novas mensagens de erro surgiram, senão ok ou não configurada. */
    private static String stateOf(boolean configured, List<String> errors, int errorsBefore) {
        if (errors.size() > errorsBefore) {
            return "error";
        }
        return configured ? "ok" : "unconfigured";
    }

    public DashboardSnapshot last() {
        return last;
    }

    public synchronized void start() {
        stop();
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "devhub-monitor");
            t.setDaemon(true);
            return t;
        });
        int minutes = Math.max(1, services.config().pollingMinutes);
        executor.scheduleWithFixedDelay(this::safeRefresh, 0, minutes, TimeUnit.MINUTES);
    }

    public synchronized void restart() {
        start();
    }

    public synchronized void stop() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    /** Dispara uma atualização imediata (botão "Atualizar"), na mesma thread do monitor. */
    public void refreshNow() {
        ScheduledExecutorService current;
        synchronized (this) {
            current = executor;
        }
        if (current != null) {
            current.execute(this::safeRefresh);
        }
    }

    /**
     * O ScheduledExecutorService engole exceções de tarefas agendadas sem imprimir nada e, quando uma
     * escapa, deixa de agendar as próximas execuções. Por isso o ciclo é protegido e o erro registrado.
     */
    private void safeRefresh() {
        try {
            refresh();
        } catch (Throwable t) {
            System.err.println("[DevHub] Falha no ciclo de atualização: " + t);
            t.printStackTrace();
        }
    }

    void refresh() {
        long startedAt = System.nanoTime();
        AppConfig cfg = services.config();
        List<String> errors = new ArrayList<>();
        DashboardSnapshot previous = last;

        List<TaskItem> tasks = previous == null ? List.of() : previous.tasks();
        long todaySeconds = previous == null ? 0 : previous.todaySeconds();
        List<PullRequestItem> prs = previous == null ? List.of() : previous.pullRequests();
        List<BuildItem> builds = previous == null ? List.of() : previous.builds();
        List<AgendaEvent> agenda = previous == null ? List.of() : previous.agenda();

        JiraService jira = services.jira();
        int before = errors.size();
        report("Jira", "loading", 0.0);
        if (jira.isConfigured()) {
            try {
                TodayWork work = jira.todayWork();
                todaySeconds = work.totalSeconds();
                tasks = jira.myOpenTasks(work.secondsByKey());
            } catch (RuntimeException e) {
                errors.add("Jira: " + e.getMessage());
            }
        }
        report("Jira", stateOf(jira.isConfigured(), errors, before), 0.25);

        PullRequestProvider git = services.pullRequests();
        before = errors.size();
        report("Pull requests", "loading", 0.25);
        if (git.isConfigured()) {
            try {
                prs = git.fetchOpenPullRequests();
                notifyPullRequestChanges(prs, cfg);
                notifyClosedPullRequests(prs, cfg);
            } catch (RuntimeException e) {
                errors.add("Git: " + e.getMessage());
            }
        }
        report("Pull requests", stateOf(git.isConfigured(), errors, before), 0.5);

        BuildProvider build = services.build();
        before = errors.size();
        report("Builds", "loading", 0.5);
        if (build.projectsError() != null) {
            errors.add("Build: " + build.projectsError());
        } else if (build.isConfigured()) {
            try {
                builds = build.fetchAll();
                notifyBuildChanges(builds, cfg);
            } catch (RuntimeException e) {
                errors.add("Build: " + e.getMessage());
            }
        }
        report("Builds", stateOf(build.isConfigured(), errors, before), 0.75);

        GoogleCalendarService calendar = services.calendar();
        before = errors.size();
        report("Agenda", "loading", 0.75);
        if (calendar.isConfigured()) {
            try {
                agenda = calendar.todayEvents();
            } catch (RuntimeException e) {
                errors.add("Agenda: " + e.getMessage());
            }
        }
        report("Agenda", stateOf(calendar.isConfigured(), errors, before), 1.0);

        services.persistState();

        DashboardSnapshot snapshot = new DashboardSnapshot(
                tasks, todaySeconds, prs, builds, agenda, errors, ZonedDateTime.now());
        last = snapshot;
        System.err.printf("[DevHub] Ciclo concluído em %.1fs: %d tarefas, %d PRs, %d builds, %d eventos, %d alertas%n",
                (System.nanoTime() - startedAt) / 1e9, tasks.size(), prs.size(), builds.size(), agenda.size(), errors.size());
        for (Listener listener : listeners) {
            listener.onSnapshot(snapshot);
        }
    }

    private void notifyPullRequestChanges(List<PullRequestItem> prs, AppConfig cfg) {
        for (PullRequestItem pr : prs) {
            String stateKey = PR_PREFIX + pr.key();
            String ciKey = CI_PREFIX + pr.key();
            String previousStatus = cfg.lastStates.get(stateKey);
            String previousCi = cfg.lastStates.get(ciKey);

            String title = "PR " + pr.repo() + ": " + pr.status().label();
            String body = pr.title() + " (#" + pr.number() + ")";
            boolean changed = !pr.status().name().equals(previousStatus);
            if (pr.status() == PrStatus.CHANGES_REQUESTED && changed) {
                // Alteração solicitada: popup que permanece na tela até ser fechado (inclui a primeira vez que aparece).
                notifications.showUrgent(title, body);
            } else if (previousStatus != null && changed) {
                // Demais mudanças de status: toast comum. Primeira vez que o PR aparece: só registra.
                notifications.show(title, body);
            }
            if (previousCi != null && !previousCi.equals(pr.ci().name()) && pr.ci() == CiStatus.FAILURE) {
                notifications.show("Build do PR quebrou", pr.repo() + " · " + pr.title());
            }
            cfg.lastStates.put(stateKey, pr.status().name());
            cfg.lastStates.put(ciKey, pr.ci().name());
        }
    }

    /** PRs que estavam abertos e sumiram da lista: consulta se foram mergeados ou fechados. */
    private void notifyClosedPullRequests(List<PullRequestItem> openNow, AppConfig cfg) {
        Set<String> openKeys = openNow.stream().map(PullRequestItem::key).collect(Collectors.toSet());
        List<String> tracked = cfg.lastStates.keySet().stream()
                .filter(k -> k.startsWith(PR_PREFIX))
                .toList();

        for (String stored : tracked) {
            String key = stored.substring(PR_PREFIX.length());
            if (openKeys.contains(key)) {
                continue;
            }
            int hash = key.lastIndexOf('#');
            if (hash <= 0) {
                cfg.lastStates.remove(stored);
                continue;
            }
            try {
                String repo = key.substring(0, hash);
                int number = Integer.parseInt(key.substring(hash + 1));
                PrStatus finalStatus = services.pullRequests().closedState(repo, number);
                notifications.show("PR " + repo + ": " + finalStatus.label(), "Pull request #" + number + " foi " +
                        (finalStatus == PrStatus.MERGED ? "mergeado." : "fechado."));
            } catch (RuntimeException e) {
                // Mantém o registro para tentar novamente no próximo ciclo.
                continue;
            }
            cfg.lastStates.remove(stored);
            cfg.lastStates.remove(CI_PREFIX + key);
        }
    }

    private void notifyBuildChanges(List<BuildItem> builds, AppConfig cfg) {
        for (BuildItem build : builds) {
            String stateKey = BUILD_PREFIX + build.project();
            String previous = cfg.lastStates.get(stateKey);
            String current = build.state().name();
            boolean wasRunning = "IN_PROGRESS".equals(previous) || "QUEUED".equals(previous);
            boolean finished = build.state() == BuildState.SUCCESS || build.state() == BuildState.FAILURE;
            if (wasRunning && finished) {
                notifications.show("Versão " + build.project() + (build.state() == BuildState.SUCCESS
                                ? " gerada com sucesso" : " falhou"),
                        "Execução #" + build.runNumber());
            }
            cfg.lastStates.put(stateKey, current);

            String releaseKey = RELEASE_PREFIX + build.project();
            String previousTag = cfg.lastStates.get(releaseKey);
            if (build.published() && !build.releaseTag().equals(previousTag)) {
                if (previousTag != null) {
                    notifications.show("Versão publicada: " + build.project(), "Tag " + build.releaseTag());
                }
                cfg.lastStates.put(releaseKey, build.releaseTag());
            }
        }
    }
}
