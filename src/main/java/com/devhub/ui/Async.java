package com.devhub.ui;

import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;
import javafx.stage.Window;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Executa chamadas de rede fora da thread de UI e devolve o resultado via Platform.runLater. */
public final class Async {

    private static final ExecutorService POOL = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "devhub-ui-task");
        t.setDaemon(true);
        return t;
    });

    private Async() {
    }

    public static <T> void run(Supplier<T> work, Consumer<T> onSuccess, Consumer<Throwable> onError) {
        POOL.execute(() -> {
            try {
                T result = work.get();
                Platform.runLater(() -> onSuccess.accept(result));
            } catch (Throwable t) {
                Platform.runLater(() -> onError.accept(t));
            }
        });
    }

    public static String messageOf(Throwable t) {
        return t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
    }

    public static void alertError(Window owner, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR, message);
        alert.setHeaderText("Não foi possível concluir");
        alert.initOwner(owner);
        applyTheme(alert.getDialogPane());
        alert.showAndWait();
    }

    /** Pergunta sim/não. Retorna true só se o usuário escolher o botão de confirmação. */
    public static boolean confirm(Window owner, String title, String message, String yesText, String noText) {
        ButtonType yes = new ButtonType(yesText, ButtonBar.ButtonData.YES);
        ButtonType no = new ButtonType(noText, ButtonBar.ButtonData.NO);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, yes, no);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.initOwner(owner);
        applyTheme(alert.getDialogPane());
        return alert.showAndWait().filter(button -> button == yes).isPresent();
    }

    /** Aplica o tema de cor atual a diálogos. */
    public static void applyTheme(DialogPane pane) {
        ThemeManager.apply(pane);
    }
}
