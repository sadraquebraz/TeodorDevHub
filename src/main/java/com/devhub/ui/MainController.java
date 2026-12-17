package com.devhub.ui;

import com.devhub.config.ConfigStore;
import com.devhub.model.Models.AgendaEvent;
import com.devhub.model.Models.BuildItem;
import com.devhub.model.Models.BuildState;
import com.devhub.model.Models.CiStatus;
import com.devhub.model.Models.CommitInfo;
import com.devhub.model.Models.DashboardSnapshot;
import com.devhub.model.Models.PrStatus;
import com.devhub.model.Models.PullRequestItem;
import com.devhub.model.Models.TaskItem;
import com.devhub.model.Models.WorkRequest;
import com.devhub.model.TimeFormat;
import com.devhub.service.AppServices;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.Callback;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/** Controller da tela principal (main.fxml). */
public class MainController {

    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter COMMIT_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    @FXML private Label lblTodayHours;
    @FXML private Label lblGoal;
    @FXML private Label lblUpdated;
    @FXML private Label lblStatus;
    @FXML private Label lblNextEvent;
    @FXML private ProgressBar progressDaily;

    @FXML private TableView<TaskItem> tblTasks;
    @FXML private TableColumn<TaskItem, String> colKey;
    @FXML private TableColumn<TaskItem, String> colTitle;
    @FXML private TableColumn<TaskItem, String> colTaskStatus;
    @FXML private TableColumn<TaskItem, String> colHours;

    @FXML private TableView<PullRequestItem> tblPrs;
    @FXML private TableColumn<PullRequestItem, String> colPrRepo;
    @FXML private TableColumn<PullRequestItem, String> colPrTitle;
    @FXML private TableColumn<PullRequestItem, String> colPrBranch;
    @FXML private TableColumn<PullRequestItem, PrStatus> colPrStatus;
    @FXML private TableColumn<PullRequestItem, CiStatus> colPrCi;
    @FXML private TableColumn<PullRequestItem, String> colPrCommit;
    @FXML private TableColumn<PullRequestItem, String> colPrRequestedBy;

    @FXML private TableView<BuildItem> tblBuilds;
    @FXML private TableColumn<BuildItem, String> colBuildProject;
    @FXML private TableColumn<BuildItem, BuildState> colBuildState;
    @FXML private TableColumn<BuildItem, String> colBuildRun;
    @FXML private TableColumn<BuildItem, String> colBuildPublication;

    @FXML private ListView<AgendaEvent> lstAgenda;

    private final ObservableList<TaskItem> tasks = FXCollections.observableArrayList();
    private final ObservableList<PullRequestItem> pullRequests = FXCollections.observableArrayList();
    private final ObservableList<BuildItem> builds = FXCollections.observableArrayList();
    private final ObservableList<AgendaEvent> agenda = FXCollections.observableArrayList();

    private AppServices services;
    private AgendaEvent nextEvent;

    public void setServices(AppServices services) {
        this.services = Objects.requireNonNull(services);
    }

    @FXML
    public void initialize() {
        colKey.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().key()));
        colTitle.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().summary()));
        colTaskStatus.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status()));
        colHours.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().secondsToday() > 0 ? TimeFormat.format(c.getValue().secondsToday()) : "—"));
        tblTasks.setItems(tasks);
        tblTasks.setOnMouseClicked(e -> {
            TaskItem selected = tblTasks.getSelectionModel().getSelectedItem();
            if (e.getClickCount() == 2 && selected != null) {
                String url = jiraIssueUrl(selected.key());
                if (url != null) {
                    openUrl(url);
                }
            }
        });

        colPrRepo.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().repo()));
        colPrTitle.setCellValueFactory(c -> new SimpleStringProperty("#" + c.getValue().number() + " " + c.getValue().title()));
        colPrBranch.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().branch()));
        colPrStatus.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().status()));
        colPrStatus.setCellFactory(coloredCell(PrStatus::label, MainController::colorForPr));
        colPrCi.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().ci()));
        colPrCi.setCellFactory(coloredCell(CiStatus::label, MainController::colorForCi));
        colPrCommit.setCellValueFactory(c -> new SimpleStringProperty(formatCommit(c.getValue().lastCommit())));
        colPrRequestedBy.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().requestedBy().isBlank() ? "—" : c.getValue().requestedBy()));
        tblPrs.setItems(pullRequests);
        tblPrs.setOnMouseClicked(e -> {
            PullRequestItem selected = tblPrs.getSelectionModel().getSelectedItem();
            if (e.getClickCount() == 2 && selected != null && !selected.url().isBlank()) {
                openUrl(selected.url());
            }
        });

        colBuildProject.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().project()));
        colBuildState.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().state()));
        colBuildState.setCellFactory(coloredCell(BuildState::label, MainController::colorForBuild));
        colBuildRun.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().runNumber() > 0 ? "#" + c.getValue().runNumber() : "—"));
        colBuildPublication.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().published() ? "Publicada (" + c.getValue().releaseTag() + ")" : "Pendente"));
        tblBuilds.setItems(builds);

        lstAgenda.setItems(agenda);
        lstAgenda.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(AgendaEvent event, boolean empty) {
                super.updateItem(event, empty);
                if (empty || event == null) {
                    setText(null);
                    setGraphic(null);
                    getStyleClass().remove("next-event");
                    return;
                }
                String link = event.meetLink() == null ? "" : "\n🔗 " + event.meetLink();
                setText(event.start().format(HOUR) + " – " + event.end().format(HOUR) + "\n" + event.title() + link);
                if (event == nextEvent && !getStyleClass().contains("next-event")) {
                    getStyleClass().add("next-event");
                } else if (event != nextEvent) {
                    getStyleClass().remove("next-event");
                }
            }
        });
        lstAgenda.setOnMouseClicked(e -> {
            AgendaEvent selected = lstAgenda.getSelectionModel().getSelectedItem();
            if (e.getClickCount() == 2 && selected != null && selected.meetLink() != null) {
                openUrl(selected.meetLink());
            }
        });

        lblStatus.setText("Configure as integrações em Configurações para começar.");
    }

    /** Recebe o snapshot do monitor. Deve ser chamado na thread de UI. */
    public void applySnapshot(DashboardSnapshot snapshot) {
        tasks.setAll(snapshot.tasks());
        pullRequests.setAll(snapshot.pullRequests());
        builds.setAll(snapshot.builds());
        agenda.setAll(snapshot.agenda());

        double goalSeconds = services.config().dailyGoalHours * 3600;
        double ratio = goalSeconds <= 0 ? 0 : snapshot.todaySeconds() / goalSeconds;
        lblTodayHours.setText(TimeFormat.format(snapshot.todaySeconds()));
        progressDaily.setProgress(Math.min(ratio, 1.0));
        lblGoal.setText(String.format("de %.0fh  (%.0f%%)", services.config().dailyGoalHours, ratio * 100));

        ZonedDateTime now = ZonedDateTime.now();
        nextEvent = snapshot.agenda().stream()
                .filter(e -> e.start().isAfter(now))
                .findFirst()
                .orElse(null);
        lblNextEvent.setText(nextEvent == null
                ? "Nenhum compromisso pela frente hoje."
                : "Próximo: " + nextEvent.start().format(HOUR) + " — " + nextEvent.title());
        lstAgenda.refresh();

        lblUpdated.setText("Atualizado às " + snapshot.updatedAt().format(HOUR));
        lblStatus.setText(snapshot.errors().isEmpty()
                ? "Tudo sincronizado."
                : String.join("  |  ", snapshot.errors()));
    }

    @FXML
    public void onRefresh() {
        lblStatus.setText("Atualizando...");
        services.monitor().refreshNow();
    }

    @FXML
    public void onLogWork() {
        String selectedKey = Optional.ofNullable(tblTasks.getSelectionModel().getSelectedItem())
                .map(TaskItem::key)
                .orElse(null);
        WorklogDialog.show(owner(), services, selectedKey, false).ifPresent(this::submitWork);
    }

    @FXML
    public void onThirdPartyWork() {
        WorklogDialog.show(owner(), services, null, true).ifPresent(this::submitWork);
    }

    @FXML
    public void onAssignTask() {
        if (AssignTaskDialog.show(owner(), services)) {
            onRefresh();
        }
    }

    /** Copia o manual embutido para ~/.devhub/ajuda/ajuda.html e o abre no navegador. */
    @FXML
    public void onHelp() {
        try {
            Path dir = ConfigStore.baseDir().resolve("ajuda");
            Files.createDirectories(dir);
            Path file = dir.resolve("ajuda.html");
            try (InputStream in = Objects.requireNonNull(getClass().getResourceAsStream("/help/ajuda.html"),
                    "Manual não encontrado no aplicativo.")) {
                Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
            }
            openUrl(file.toUri().toString());
        } catch (Exception e) {
            lblStatus.setText("Não foi possível abrir a ajuda: " + e.getMessage());
        }
    }

    @FXML
    public void onOpenSettings() {
        try {
            FXMLLoader loader = new FXMLLoader(Objects.requireNonNull(getClass().getResource("/fxml/settings.fxml")));
            Scene scene = new Scene(loader.load(), 720, 760);
            scene.getStylesheets().setAll(ThemeManager.stylesheets());
            SettingsController controller = loader.getController();
            controller.setServices(services);

            Stage stage = new Stage();
            stage.initOwner(owner());
            stage.initModality(Modality.WINDOW_MODAL);
            stage.setTitle("Teodor [DevHub] · Configurações");
            stage.setScene(scene);
            stage.showAndWait();
            // Salvar aplica o tema da configuração; Cancelar ou fechar volta ao que está salvo.
            ThemeManager.useConfig(services.config());
            ThemeManager.applyToOpenWindows();
            onRefresh();
        } catch (Exception e) {
            Async.alertError(owner(), "Não foi possível abrir as configurações: " + e.getMessage());
        }
    }

    private void submitWork(WorkRequest request) {
        lblStatus.setText("Lançando " + TimeFormat.format(request.seconds()) + " em " + request.key() + "...");
        Async.run(() -> {
            services.jira().logWork(request);
            return request;
        }, done -> {
            lblStatus.setText("Lançamento de " + TimeFormat.format(done.seconds()) + " em " + done.key() + " registrado.");
            onRefresh();
        }, error -> Async.alertError(owner(), Async.messageOf(error)));
    }

    private Stage owner() {
        return (Stage) lblStatus.getScene().getWindow();
    }

    /** Link da tarefa no Jira (https://{site}/browse/{chave}); null se o domínio do Jira não estiver configurado. */
    private String jiraIssueUrl(String key) {
        String domain = services == null || services.config().jiraDomain == null ? "" : services.config().jiraDomain.trim();
        domain = domain.replaceFirst("^https?://", "").replaceAll("/+$", "");
        return domain.isBlank() ? null : "https://" + domain + "/browse/" + key;
    }

    private static void openUrl(String url) {
        try {
            java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));
        } catch (Exception ignored) {
            // Sem navegador disponível: nada a fazer além de não quebrar a UI.
        }
    }

    /** "16/12/2026 10:30 · Fulano" no fuso local; "—" quando o commit não foi carregado. */
    static String formatCommit(CommitInfo commit) {
        if (commit == null || commit.at() == null) {
            return "—";
        }
        String when = commit.at().atZone(ZoneId.systemDefault()).format(COMMIT_DATE);
        return commit.author() == null || commit.author().isBlank() ? when : when + " · " + commit.author();
    }

    /** Células de status usam classes CSS (status-ok, status-error...), para mudar com o tema. */
    private static <S, T> Callback<TableColumn<S, T>, TableCell<S, T>> coloredCell(
            Function<T, String> text, Function<T, String> statusClass) {
        return column -> new TableCell<>() {
            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll(STATUS_CLASSES);
                getStyleClass().remove("status-cell");
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(text.apply(item));
                    getStyleClass().addAll("status-cell", statusClass.apply(item));
                }
            }
        };
    }

    private static final List<String> STATUS_CLASSES = List.of(
            "status-ok", "status-warn", "status-error", "status-info", "status-muted", "status-text", "status-change");

    private static String colorForPr(PrStatus status) {
        return switch (status) {
            case MERGED, APPROVED -> "status-ok";
            case CHANGES_REQUESTED -> "status-change";
            case UPDATED -> "status-info";
            case CONFLICT -> "status-error";
            case CLOSED -> "status-muted";
            case OPEN -> "status-text";
        };
    }

    private static String colorForCi(CiStatus ci) {
        return switch (ci) {
            case SUCCESS -> "status-ok";
            case FAILURE -> "status-error";
            case PENDING -> "status-warn";
            case UNKNOWN -> "status-muted";
        };
    }

    private static String colorForBuild(BuildState state) {
        return switch (state) {
            case SUCCESS -> "status-ok";
            case FAILURE -> "status-error";
            case IN_PROGRESS, QUEUED -> "status-warn";
            case UNKNOWN -> "status-muted";
        };
    }
}
