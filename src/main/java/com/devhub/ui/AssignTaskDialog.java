package com.devhub.ui;

import com.devhub.model.Models.IssueRef;
import com.devhub.service.AppServices;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Modal para assumir uma tarefa existente (atribui ao meu usuário) ou criar uma nova já atribuída a mim.
 * Retorna true se algo foi alterado, para que o painel seja atualizado.
 */
public final class AssignTaskDialog {

    private AssignTaskDialog() {
    }

    public static boolean show(Window owner, AppServices services) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Adicionar / assumir tarefa");
        dialog.setHeaderText("Assuma uma tarefa existente ou crie uma nova atribuída a você.");
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        Async.applyTheme(dialog.getDialogPane());

        AtomicBoolean changed = new AtomicBoolean(false);
        Label status = new Label();
        status.setWrapText(true);
        status.getStyleClass().add("muted");

        // ---- Seção 1: buscar e assumir ----
        TextField searchField = new TextField();
        searchField.setPromptText("Chave (PROJ-123) ou texto");
        HBox.setHgrow(searchField, Priority.ALWAYS);
        Button searchButton = new Button("Buscar");
        searchButton.getStyleClass().add("btn-secondary");
        ListView<IssueRef> results = new ListView<>();
        results.setPrefHeight(140);
        results.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(IssueRef item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null
                        : item.key() + " — " + item.summary() + "  [" + item.status() + "]"
                        + (item.assignee() == null ? "" : "  · " + item.assignee()));
            }
        });
        Button assumeButton = new Button("Assumir selecionada");
        assumeButton.getStyleClass().add("btn-primary");
        assumeButton.setDisable(true);
        results.getSelectionModel().selectedItemProperty()
                .addListener((obs, old, sel) -> assumeButton.setDisable(sel == null));

        searchButton.setOnAction(e -> runSearch(services, searchField.getText(), searchButton, results, status));
        searchField.setOnAction(e -> runSearch(services, searchField.getText(), searchButton, results, status));

        assumeButton.setOnAction(e -> {
            IssueRef selected = results.getSelectionModel().getSelectedItem();
            if (selected == null) {
                return;
            }
            assumeButton.setDisable(true);
            Async.run(() -> {
                services.jira().assignToMe(selected.key());
                return selected.key();
            }, key -> {
                changed.set(true);
                status.setText(key + " atribuída a você.");
                assumeButton.setDisable(false);
            }, error -> {
                status.setText(Async.messageOf(error));
                assumeButton.setDisable(false);
            });
        });

        // ---- Seção 2: criar nova tarefa ----
        TextField projectField = new TextField();
        projectField.setPromptText("Chave do projeto, ex.: PROJ");
        TextField typeField = new TextField("Tarefa");
        TextField summaryField = new TextField();
        summaryField.setPromptText("Título da tarefa");
        Button createButton = new Button("Criar e atribuir a mim");
        createButton.getStyleClass().add("btn-primary");

        createButton.setOnAction(e -> {
            String project = projectField.getText();
            String type = typeField.getText();
            String summary = summaryField.getText();
            if (project.isBlank() || summary.isBlank()) {
                status.setText("Informe o projeto e o título.");
                return;
            }
            createButton.setDisable(true);
            Async.run(() -> services.jira().createTask(project, type, summary),
                    key -> {
                        changed.set(true);
                        status.setText("Criada " + key + " e atribuída a você.");
                        summaryField.clear();
                        createButton.setDisable(false);
                    },
                    error -> {
                        status.setText(Async.messageOf(error));
                        createButton.setDisable(false);
                    });
        });

        GridPane createGrid = new GridPane();
        createGrid.setHgap(12);
        createGrid.setVgap(10);
        ColumnConstraints fieldCol = new ColumnConstraints();
        fieldCol.setHgrow(Priority.ALWAYS);
        createGrid.getColumnConstraints().addAll(new ColumnConstraints(), fieldCol);
        createGrid.add(new Label("Projeto"), 0, 0);
        createGrid.add(projectField, 1, 0);
        createGrid.add(new Label("Tipo"), 0, 1);
        createGrid.add(typeField, 1, 1);
        createGrid.add(new Label("Título"), 0, 2);
        createGrid.add(summaryField, 1, 2);

        HBox searchRow = new HBox(8, searchField, searchButton);
        searchRow.setAlignment(Pos.CENTER_LEFT);

        VBox content = new VBox(10,
                new Label("Buscar tarefa existente"),
                searchRow,
                results,
                assumeButton,
                new Separator(),
                new Label("Criar nova tarefa"),
                createGrid,
                createButton,
                status);
        content.setPadding(new Insets(12, 0, 0, 0));
        content.setPrefWidth(560);
        dialog.getDialogPane().setContent(content);

        dialog.showAndWait();
        return changed.get();
    }

    private static void runSearch(AppServices services, String term, Button searchButton,
                                  ListView<IssueRef> results, Label status) {
        searchButton.setDisable(true);
        Async.run(() -> services.jira().search(term),
                found -> {
                    searchButton.setDisable(false);
                    results.getItems().setAll(found);
                    status.setText(found.isEmpty() ? "Nenhuma tarefa encontrada." : "");
                },
                error -> {
                    searchButton.setDisable(false);
                    status.setText(Async.messageOf(error));
                });
    }
}
