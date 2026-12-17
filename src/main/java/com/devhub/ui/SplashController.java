package com.devhub.ui;

import com.devhub.model.Models.DashboardSnapshot;
import com.devhub.model.TimeFormat;
import com.devhub.service.AppServices;
import com.devhub.service.MonitorService.LoadStep;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.util.Duration;

import java.util.List;
import java.util.Objects;

/**
 * Controlador da tela de abertura (splash.fxml), com a arte do Teodor.
 * A barra mostra a etapa atual (de 1 a 8, da leitura das configurações até a abertura da janela).
 * Ela avança com o tempo, mas nunca passa do progresso real: a carga real pode atrasar a barra,
 * e a barra só chega a 100% depois de {@link #TOTAL_SECONDS}.
 */
public class SplashController {

    /** Duração total da tela de abertura. */
    public static final double TOTAL_SECONDS = 12.0;

    private static final String IMAGE = "/img/teodor-splash.png";
    private static final double FADE_SECONDS = 3.5;
    private static final int TOTAL_STEPS = 8;

    @FXML private ImageView imgBackground;
    @FXML private ProgressBar progress;
    @FXML private Label lblJira;
    @FXML private Label lblGit;
    @FXML private Label lblBuild;
    @FXML private Label lblAgenda;
    @FXML private Label lblPhase;
    @FXML private Label lblPercent;

    private AppServices services;
    private Timeline ticker;
    private long startedAt;
    /** Progresso real (0 a 1), vindo dos passos de inicialização e da carga das fontes. */
    private double actual;

    @FXML
    public void initialize() {
        imgBackground.setImage(new Image(Objects.requireNonNull(getClass().getResource(IMAGE)).toExternalForm()));
        // A arte surge devagar, de transparente até 100% de opacidade.
        imgBackground.setOpacity(0);
        FadeTransition fade = new FadeTransition(Duration.seconds(FADE_SECONDS), imgBackground);
        fade.setFromValue(0);
        fade.setToValue(1);
        fade.setInterpolator(Interpolator.EASE_OUT);
        fade.play();
        show(lblJira, "Jira", "pending");
        show(lblGit, "Pull requests", "pending");
        show(lblBuild, "Builds", "pending");
        show(lblAgenda, "Agenda", "pending");
        progress.progressProperty().addListener((obs, oldValue, newValue) ->
                lblPercent.setText(Math.round(newValue.doubleValue() * 100) + "%"));

        startedAt = System.currentTimeMillis();
        ticker = new Timeline(new KeyFrame(Duration.millis(60), e -> tick()));
        ticker.setCycleCount(Timeline.INDEFINITE);
        ticker.play();
    }

    public void setServices(AppServices services) {
        this.services = Objects.requireNonNull(services);
    }

    /** Passo da inicialização (1 a 3), feito antes da primeira carga. Deve ser chamado na thread de UI. */
    public void setStep(int step, String text, double fraction) {
        lblPhase.setText("Passo " + step + " de " + TOTAL_STEPS + " · " + text);
        actual = Math.max(actual, fraction);
    }

    /** Passo reportado pelo monitor (carregando, ok, erro ou não configurado). Deve ser chamado na thread de UI. */
    public void onStep(LoadStep step) {
        Label label = labelFor(step.source());
        if (label == null) {
            return;
        }
        int number = numberFor(step.source());
        // As quatro fontes ocupam os passos 4 a 7; o monitor reporta 0..1 para toda a carga.
        double global = 0.375 + 0.5 * step.fraction();
        switch (step.state()) {
            case "loading" -> {
                show(label, step.source() + " …", "loading");
                setStep(number, loadingText(step.source()), global);
            }
            case "ok" -> {
                show(label, "✔ " + step.source(), "ok");
                setStep(number, step.source() + " concluído", global);
            }
            case "error" -> {
                show(label, "✖ " + step.source(), "error");
                setStep(number, step.source() + " com erro", global);
            }
            default -> {
                show(label, "– " + step.source(), "unconfigured");
                setStep(number, step.source() + " não configurado", global);
            }
        }
    }

    /** Resultado final da primeira carga, com os números de cada fonte. */
    public void update(DashboardSnapshot snapshot) {
        List<String> errors = snapshot.errors();
        summarize(lblJira, "Jira", services.jira().isConfigured(), "Jira:", errors,
                snapshot.tasks().size() + " tarefas · " + TimeFormat.format(snapshot.todaySeconds()) + " hoje");
        summarize(lblGit, "Pull requests", services.pullRequests().isConfigured(), "Git:", errors,
                snapshot.pullRequests().size() + " abertos");
        summarize(lblBuild, "Builds", services.build().isConfigured(), "Build:", errors,
                snapshot.builds().size() + " aplicativos");
        summarize(lblAgenda, "Agenda", services.calendar().isConfigured(), "Agenda:", errors,
                snapshot.agenda().size() + " compromissos hoje");

        setStep(TOTAL_STEPS, errors.isEmpty()
                ? "carga concluída, finalizando a abertura..."
                : "carregado com alertas: " + shorten(errors.get(0)), 1.0);
    }

    public void stop() {
        if (ticker != null) {
            ticker.stop();
        }
    }

    /** Avança a barra pelo tempo, limitada ao progresso real. Nunca volta atrás. */
    private void tick() {
        double elapsed = (System.currentTimeMillis() - startedAt) / 1000.0;
        double target = Math.min(elapsed / TOTAL_SECONDS, actual);
        if (target > progress.getProgress()) {
            progress.setProgress(target);
        }
    }

    private void summarize(Label label, String name, boolean configured, String errorPrefix,
                           List<String> errors, String okDetail) {
        for (String error : errors) {
            if (error.startsWith(errorPrefix)) {
                show(label, "✖ " + name, "error");
                return;
            }
        }
        if (!configured) {
            show(label, "– " + name, "unconfigured");
            return;
        }
        show(label, "✔ " + name + ": " + okDetail, "ok");
    }

    private void show(Label label, String text, String state) {
        label.getStyleClass().removeIf(c -> c.startsWith("step-state-"));
        label.getStyleClass().add("step-state-" + state);
        label.setText(text);
    }

    private Label labelFor(String source) {
        return switch (source) {
            case "Jira" -> lblJira;
            case "Pull requests" -> lblGit;
            case "Builds" -> lblBuild;
            case "Agenda" -> lblAgenda;
            default -> null;
        };
    }

    private static int numberFor(String source) {
        return switch (source) {
            case "Jira" -> 4;
            case "Pull requests" -> 5;
            case "Builds" -> 6;
            default -> 7;
        };
    }

    private static String loadingText(String source) {
        return switch (source) {
            case "Jira" -> "carregando tarefas e horas do Jira";
            case "Pull requests" -> "buscando pull requests e revisões";
            case "Builds" -> "consultando os últimos builds";
            case "Agenda" -> "lendo a agenda do Google Calendar";
            default -> "carregando " + source.toLowerCase();
        };
    }

    private static String shorten(String text) {
        return text.length() <= 110 ? text : text.substring(0, 107) + "...";
    }
}
