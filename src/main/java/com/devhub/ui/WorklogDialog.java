package com.devhub.ui;

import com.devhub.model.Models.IssueRef;
import com.devhub.model.Models.WorkRequest;
import com.devhub.model.TimeFormat;
import com.devhub.service.AppServices;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.stage.Window;

import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Modal de lançamento de horas.
 * Com {@code thirdParty = true} inclui busca por chave ou texto, para lançar em tarefa de outra pessoa
 * sem alterar o responsável.
 */
public final class WorklogDialog {

    private WorklogDialog() {
    }

    public static Optional<WorkRequest> show(Window owner, AppServices services, String presetKey, boolean thirdParty) {
        return show(owner, services, presetKey, thirdParty, null, false);
    }

    /** Lançamento vindo do cronômetro: tempo já preenchido e descrição obrigatória. */
    public static Optional<WorkRequest> showTimed(Window owner, AppServices services, String key, long seconds) {
        return show(owner, services, key, false, TimeFormat.format(seconds), true);
    }

    static Optional<WorkRequest> show(Window owner, AppServices services, String presetKey, boolean thirdParty,
                                      String presetTime, boolean requireDescription) {
        Dialog<WorkRequest> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle(requireDescription ? "Registrar tempo do cronômetro"
                : thirdParty ? "Lançar horas em tarefa de outra pessoa" : "Lançar horas");
        dialog.setHeaderText(requireDescription
                ? "Descreva o trabalho realizado. A descrição é registrada no Jira junto com o tempo."
                : thirdParty
                ? "Busque por chave (PROJ-456) ou texto. O responsável atual não será alterado."
                : "Registre o tempo gasto em uma tarefa.");

        ButtonType saveType = new ButtonType("Lançar", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);
        Async.applyTheme(dialog.getDialogPane());

        TextField keyField = new TextField(presetKey == null ? "" : presetKey);
        keyField.setPromptText("PROJ-123");
        TextField timeField = new TextField(presetTime == null ? "" : presetTime);
        timeField.setPromptText("ex.: 1h 30m, 45m");
        TextArea descField = new TextArea();
        descField.setPromptText("Descrição opcional");
        descField.setPrefRowCount(3);
        descField.setWrapText(true);
        Label assigneeLabel = new Label();
        assigneeLabel.getStyleClass().add("muted");
        Label errorLabel = new Label();
        errorLabel.getStyleClass().add("error-text");
        errorLabel.setWrapText(true);

        TextField searchField = new TextField();
        searchField.setPromptText("Chave ou texto");
        Button searchButton = new Button("Buscar");
        searchButton.getStyleClass().add("btn-secondary");
        ListView<IssueRef> results = new ListView<>();
        results.setPrefHeight(130);
        results.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(IssueRef item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null
                        : item.key() + " — " + item.summary() + "  [" + item.status() + "]");
            }
        });

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(12, 0, 0, 0));
        ColumnConstraints labelCol = new ColumnConstraints();
        ColumnConstraints fieldCol = new ColumnConstraints();
        fieldCol.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(labelCol, fieldCol);

        int row = 0;
        if (thirdParty) {
            HBox searchRow = new HBox(8, searchField, searchButton);
            searchRow.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(searchField, Priority.ALWAYS);
            grid.add(new Label("Buscar"), 0, row);
            grid.add(searchRow, 1, row++);
            grid.add(results, 1, row++);
        }
        grid.add(new Label("Chave"), 0, row);
        grid.add(keyField, 1, row++);
        grid.add(new Label("Responsável"), 0, row);
        grid.add(assigneeLabel, 1, row++);
        grid.add(new Label("Tempo"), 0, row);
        grid.add(timeField, 1, row++);
        grid.add(new Label("Descrição"), 0, row);
        grid.add(descField, 1, row++);
        grid.add(errorLabel, 1, row);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().setMinWidth(520);

        if (thirdParty) {
            Runnable search = () -> {
                String term = searchField.getText();
                searchButton.setDisable(true);
                Async.run(() -> services.jira().search(term),
                        found -> {
                            searchButton.setDisable(false);
                            results.getItems().setAll(found);
                            errorLabel.setText(found.isEmpty() ? "Nenhuma tarefa encontrada." : "");
                        },
                        error -> {
                            searchButton.setDisable(false);
                            errorLabel.setText(Async.messageOf(error));
                        });
            };
            searchButton.setOnAction(e -> search.run());
            searchField.setOnAction(e -> search.run());
            results.getSelectionModel().selectedItemProperty().addListener((obs, old, sel) -> {
                if (sel != null) {
                    keyField.setText(sel.key());
                    assigneeLabel.setText(sel.assignee() == null ? "Sem responsável" : sel.assignee());
                }
            });
        }

        AtomicReference<WorkRequest> pending = new AtomicReference<>();
        Node okNode = dialog.getDialogPane().lookupButton(saveType);
        // Valida antes de fechar: se houver erro, consome o evento e mantém o diálogo aberto.
        okNode.addEventFilter(ActionEvent.ACTION, event -> {
            try {
                pending.set(buildRequest(keyField.getText(), timeField.getText(), descField.getText(), requireDescription));
            } catch (IllegalArgumentException ex) {
                errorLabel.setText(ex.getMessage());
                event.consume();
            }
        });
        dialog.setResultConverter(button -> button == saveType ? pending.get() : null);
        return dialog.showAndWait();
    }

    static WorkRequest buildRequest(String key, String time, String description) {
        return buildRequest(key, time, description, false);
    }

    static WorkRequest buildRequest(String key, String time, String description, boolean requireDescription) {
        String normalizedKey = key == null ? "" : key.trim().toUpperCase(Locale.ROOT);
        if (!normalizedKey.matches("[A-Z][A-Z0-9]+-\\d+")) {
            throw new IllegalArgumentException("Chave inválida. Use o formato PROJ-123.");
        }
        String text = description == null ? "" : description.trim();
        if (requireDescription && text.isBlank()) {
            throw new IllegalArgumentException("Descreva o trabalho realizado antes de registrar.");
        }
        long seconds = TimeFormat.parseToSeconds(time);
        return new WorkRequest(normalizedKey, seconds, text);
    }
}
