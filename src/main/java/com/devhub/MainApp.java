package com.devhub;

import com.devhub.config.AppConfig;
import com.devhub.config.ConfigStore;
import com.devhub.notification.NotificationService;
import com.devhub.service.AppServices;
import com.devhub.ui.MainController;
import com.devhub.ui.SplashController;
import com.devhub.ui.ThemeManager;
import javafx.animation.PauseTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Aplicação JavaFX: mostra a tela de abertura por {@link SplashController#TOTAL_SECONDS} segundos,
 * enquanto as etapas de inicialização e a primeira carga de Jira, PRs, builds e agenda acontecem;
 * depois abre a janela principal e integra com a bandeja do sistema.
 */
public class MainApp extends Application {

    /** Tempo máximo de espera pela primeira carga; passado isso a janela principal abre mesmo assim. */
    private static final Duration MAX_SPLASH_WAIT = Duration.seconds(180);
    /** Tempo que a tela de abertura fica com a barra cheia, antes de abrir a janela principal. */
    private static final Duration SPLASH_HOLD = Duration.seconds(1.0);
    /** Tempo mínimo total com a tela de abertura visível. */
    private static final Duration MIN_SPLASH = Duration.seconds(SplashController.TOTAL_SECONDS);

    private Stage stage;
    private AppServices services;
    private MainController controller;

    @Override
    public void start(Stage primaryStage) throws Exception {
        this.stage = primaryStage;
        Platform.setImplicitExit(false);
        long splashStart = System.currentTimeMillis();

        // 1) Tela de abertura aparece primeiro, com a barra mostrando cada etapa.
        FXMLLoader splashLoader = new FXMLLoader(Objects.requireNonNull(getClass().getResource("/fxml/splash.fxml")));
        Parent splashRoot = splashLoader.load();
        SplashController splashController = splashLoader.getController();

        Stage splash = new Stage(StageStyle.UNDECORATED);
        splash.setTitle("Teodor [DevHub]");
        Scene splashScene = new Scene(splashRoot);
        splashScene.getStylesheets().add(Objects.requireNonNull(getClass().getResource("/css/splash.css")).toExternalForm());
        splash.setScene(splashScene);
        splash.centerOnScreen();
        splash.show();
        splashController.setStep(1, "Lendo configurações...", 0.05);

        // 2) Configurações e serviços.
        ConfigStore store = new ConfigStore();
        AppConfig config = store.load();
        ThemeManager.useConfig(config);
        Map<String, String> themeNames = new LinkedHashMap<>();
        ThemeManager.THEMES.forEach(t -> themeNames.put(t.id(), t.name()));
        NotificationService notifications = new NotificationService(
                this::showWindow, this::refreshNow, this::openSettings, this::exitApp,
                themeNames, this::chooseTheme);
        splashController.setStep(2, "Preparando serviços de Jira, Git, build e agenda...", 0.1);
        services = new AppServices(store, config, notifications);
        splashController.setServices(services);

        // 3) Tela principal (ainda não exibida).
        splashController.setStep(3, "Montando a tela principal...", 0.25);
        FXMLLoader loader = new FXMLLoader(Objects.requireNonNull(getClass().getResource("/fxml/main.fxml")));
        Parent root = loader.load();
        MainController mainController = loader.getController();
        mainController.setServices(services);
        this.controller = mainController;

        ThemeManager.useConfig(config);
        Scene scene = new Scene(root, 1280, 800);
        scene.getStylesheets().setAll(ThemeManager.stylesheets());

        primaryStage.setTitle("Teodor [DevHub]");
        primaryStage.getIcons().addAll(
                new Image(Objects.requireNonNull(getClass().getResource("/img/teodor-icon-256.png")).toExternalForm()),
                new Image(Objects.requireNonNull(getClass().getResource("/img/teodor-icon-64.png")).toExternalForm()),
                new Image(Objects.requireNonNull(getClass().getResource("/img/teodor-icon-32.png")).toExternalForm()));
        primaryStage.setMinWidth(1080);
        primaryStage.setMinHeight(680);
        primaryStage.setScene(scene);
        primaryStage.setOnCloseRequest(event -> {
            if (notifications.isTrayAvailable()) {
                // Com a bandeja disponível, fechar a janela só a esconde: o monitor continua notificando.
                event.consume();
                primaryStage.hide();
            } else {
                exitApp();
            }
        });

        AtomicBoolean opened = new AtomicBoolean(false);
        AtomicBoolean holdScheduled = new AtomicBoolean(false);
        Runnable openMain = () -> {
            if (opened.compareAndSet(false, true)) {
                splashController.stop();
                splash.close();
                primaryStage.show();
            }
        };

        // Segurança: se a primeira carga demorar demais, a janela principal abre mesmo assim.
        PauseTransition timeout = new PauseTransition(MAX_SPLASH_WAIT);
        timeout.setOnFinished(e -> openMain.run());
        timeout.play();

        // O monitor roda fora da thread de UI; o retorno para a UI passa por Platform.runLater.
        services.monitor().addStepListener(step -> Platform.runLater(() -> splashController.onStep(step)));
        services.monitor().addListener(snapshot -> Platform.runLater(() -> {
            mainController.applySnapshot(snapshot);
            splashController.update(snapshot);
            if (holdScheduled.compareAndSet(false, true)) {
                // Espera completar o tempo mínimo da tela de abertura (12 s) antes de abrir a janela.
                double elapsed = (System.currentTimeMillis() - splashStart) / 1000.0;
                double wait = Math.max(SPLASH_HOLD.toSeconds(), MIN_SPLASH.toSeconds() - elapsed);
                PauseTransition hold = new PauseTransition(Duration.seconds(wait));
                hold.setOnFinished(e -> openMain.run());
                hold.play();
            }
        }));

        services.monitor().start();
    }

    @Override
    public void stop() {
        if (services != null) {
            services.shutdown();
        }
    }

    /** Ações do menu da bandeja; o controller só existe depois de start(), por isso é lido na hora. */
    private void refreshNow() {
        if (services != null) {
            services.monitor().refreshNow();
        }
    }

    private void openSettings() {
        showWindow();
        if (controller != null) {
            controller.onOpenSettings();
        }
        if (services != null) {
            notifications().markTheme(services.config().theme);
        }
    }

    /** Escolha de cor no menu da bandeja: aplica na hora em todas as janelas e grava só o tema. */
    private void chooseTheme(String themeId) {
        ThemeManager.select(themeId);
        ThemeManager.applyToOpenWindows();
        if (services != null) {
            services.persistTheme(ThemeManager.current());
        }
    }

    private NotificationService notifications() {
        return services.notifications();
    }

    private void showWindow() {
        if (stage != null) {
            stage.show();
            stage.toFront();
        }
    }

    private void exitApp() {
        if (services != null) {
            services.shutdown();
        }
        Platform.exit();
    }
}
