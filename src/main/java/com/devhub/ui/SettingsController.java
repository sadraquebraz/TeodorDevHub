package com.devhub.ui;

import com.devhub.config.AppConfig;
import com.devhub.service.AppServices;
import com.devhub.service.GoogleCalendarService;
import com.devhub.service.JiraService;
import com.devhub.service.TeamCityService;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextArea;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.TextField;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/** Controller tela de configurações (settings.fxml): credenciais, teste de conexão e salvamento. */
public class SettingsController {

    @FXML private TextField txtJiraDomain;
    @FXML private TextField txtJiraEmail;
    @FXML private PasswordField pwJiraToken;
    @FXML private TextField txtGoal;
    @FXML private TextField txtPolling;
    @FXML private ComboBox<String> cmbProvider;
    @FXML private TextField txtGitUser;
    @FXML private PasswordField pwGitToken;
    @FXML private TextField txtGitRepos;
    @FXML private CheckBox chkReviewer;
    @FXML private TextField txtBitbucketEmail;
    @FXML private PasswordField pwBitbucketToken;
    @FXML private ComboBox<String> cmbBuildProvider;
    @FXML private TextField txtBuildUrl;
    @FXML private PasswordField pwBuildToken;
    @FXML private TextArea txtBuildProjects;
    @FXML private TextField txtCredentials;
    @FXML private Label lblGoogleStatus;
    @FXML private Label lblTest;
    @FXML private Button btnAuthGoogle;
    @FXML private ComboBox<String> cmbTheme;
    @FXML private ColorPicker pickSeed;
    @FXML private CheckBox chkDark;

    private AppServices services;

    /** Recebe os serviços e preenche os campos com a configuração atual. */
    public void setServices(AppServices services) {
        this.services = Objects.requireNonNull(services);
        AppConfig c = services.config();
        txtJiraDomain.setText(nz(c.jiraDomain));
        txtJiraEmail.setText(nz(c.jiraEmail));
        pwJiraToken.setText(nz(c.jiraToken));
        txtGoal.setText(String.valueOf(c.dailyGoalHours));
        txtPolling.setText(String.valueOf(c.pollingMinutes));
        cmbProvider.getItems().setAll("GitHub", "Bitbucket");
        cmbProvider.setValue("Bitbucket".equalsIgnoreCase(c.gitProvider) ? "Bitbucket" : "GitHub");
        txtGitUser.setText(nz(c.gitUser));
        pwGitToken.setText(nz(c.gitToken));
        txtGitRepos.setText(nz(c.gitRepos));
        chkReviewer.setSelected(c.includeReviewerPrs);
        txtBitbucketEmail.setText(nz(c.bitbucketEmail));
        pwBitbucketToken.setText(nz(c.bitbucketToken));
        cmbBuildProvider.getItems().setAll("GitHub Actions", "TeamCity");
        cmbBuildProvider.setValue("TeamCity".equalsIgnoreCase(c.buildProvider) ? "TeamCity" : "GitHub Actions");
        txtBuildUrl.setText(nz(c.buildUrl));
        pwBuildToken.setText(nz(c.buildToken));
        txtBuildProjects.setText(nz(c.buildProjects));
        txtCredentials.setText(nz(c.googleCredentialsPath));
        cmbTheme.getItems().setAll(ThemeManager.THEMES.stream().map(ThemeManager.Theme::name).toList());
        cmbTheme.setValue(ThemeManager.nameOf(c.theme));
        pickSeed.setValue(seedColor(c.themeSeed));
        chkDark.setSelected(c.themeDark);
        // Prévia ao vivo: as janelas abertas já mudam. Cancelar desfaz (ver MainController).
        cmbTheme.setOnAction(e -> previewTheme());
        pickSeed.setOnAction(e -> previewTheme());
        chkDark.setOnAction(e -> previewTheme());
        refreshGoogleStatus();
    }

    /** Aplica o tema escolhido nos campos (sem salvar). Para o personalizado, regenera com a cor e o modo atuais. */
    private void previewTheme() {
        String id = ThemeManager.idOf(cmbTheme.getValue());
        if (ThemeManager.GENERATED_ID.equals(id)) {
            ThemeManager.generate(seedHex(), chkDark.isSelected());
        }
        ThemeManager.select(id);
        ThemeManager.applyToOpenWindows();
    }

    private static Color seedColor(String hex) {
        try {
            return Color.web(hex == null || hex.isBlank() ? "#2563EB" : hex.trim());
        } catch (IllegalArgumentException e) {
            return Color.web("#2563EB");
        }
    }

    private String seedHex() {
        Color color = pickSeed.getValue() == null ? Color.web("#2563EB") : pickSeed.getValue();
        return String.format("#%02X%02X%02X",
                (int) Math.round(color.getRed() * 255),
                (int) Math.round(color.getGreen() * 255),
                (int) Math.round(color.getBlue() * 255));
    }

    @FXML
    public void onTestJira() {
        AppConfig draft = collect();
        runTest("Jira", () -> "conectado como " + new JiraService(draft).testConnection());
    }

    @FXML
    public void onTestGit() {
        AppConfig draft = collect();
        String provider = draft.gitProvider;
        runTest(provider, () -> "conectado como " + AppServices.createPullRequestProvider(draft).testConnection());
    }

    @FXML
    public void onTestBuild() {
        AppConfig draft = collect();
        runTest("Build", () -> AppServices.createBuildProvider(draft).testConnection());
    }

    /** Preenche a caixa de projetos com todas as configurações do TeamCity, sem apagar o que já existe. */
    @FXML
    public void onImportBuilds() {
        AppConfig draft = collect();
        lblTest.setText("TeamCity: importando configurações...");
        Async.run(() -> new TeamCityService(draft).importAllBuildTypes(), imported -> {
            String before = txtBuildProjects.getText();
            List<String> merged = mergeProjects(before, imported);
            int added = merged.size() - (int) before.lines().filter(l -> !l.isBlank()).count();
            txtBuildProjects.setText(String.join("\n", merged));
            lblTest.setText("TeamCity: " + imported.size() + " configurações no servidor, " + added
                    + " adicionadas à lista. Revise e clique em Salvar.");
        }, error -> lblTest.setText("TeamCity: " + Async.messageOf(error)));
    }

    /** Acrescenta as linhas importadas cujo buildTypeId ainda não está na lista atual. */
    static List<String> mergeProjects(String current, List<String> imported) {
        List<String> result = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (String line : current.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            result.add(line.trim());
            String[] parts = line.split(";");
            if (parts.length >= 2) {
                ids.add(parts[1].trim());
            }
        }
        for (String line : imported) {
            String id = line.substring(line.lastIndexOf(';') + 1);
            if (ids.add(id)) {
                result.add(line);
            }
        }
        return result;
    }

    @FXML
    public void onAuthGoogle() {
        AppConfig draft = collect();
        btnAuthGoogle.setDisable(true);
        lblGoogleStatus.setText("Aguardando autorização no navegador...");
        Async.run(() -> {
            GoogleCalendarService calendar = new GoogleCalendarService(draft);
            calendar.authorize();
            return "Conta Google autenticada.";
        }, msg -> {
            btnAuthGoogle.setDisable(false);
            lblTest.setText(msg);
            refreshGoogleStatus();
        }, error -> {
            btnAuthGoogle.setDisable(false);
            lblGoogleStatus.setText("Falha na autenticação.");
            lblTest.setText("Google: " + Async.messageOf(error));
        });
    }

    @FXML
    public void onSave() {
        AppConfig updated;
        try {
            updated = collect();
        } catch (IllegalArgumentException e) {
            lblTest.setText(e.getMessage());
            return;
        }
        services.saveAndApply(updated);
        ThemeManager.useConfig(updated);
        ThemeManager.applyToOpenWindows();
        close();
    }

    @FXML
    public void onCancel() {
        close();
    }

    private void runTest(String name, Supplier<String> test) {
        lblTest.setText(name + ": testando...");
        Async.run(test::get,
                msg -> lblTest.setText(name + ": " + msg),
                error -> lblTest.setText(name + ": " + Async.messageOf(error)));
    }

    /** Lê os campos para um AppConfig novo, preservando o estado de detecção de mudanças. */
    private AppConfig collect() {
        AppConfig c = services.config().copy();
        c.jiraDomain = txtJiraDomain.getText().trim();
        c.jiraEmail = txtJiraEmail.getText().trim();
        c.jiraToken = pwJiraToken.getText().trim();
        c.dailyGoalHours = parseDouble(txtGoal.getText(), "Meta diária");
        c.pollingMinutes = (int) parseDouble(txtPolling.getText(), "Intervalo de atualização");
        if (c.pollingMinutes < 1) {
            throw new IllegalArgumentException("O intervalo deve ser de pelo menos 1 minuto.");
        }
        c.gitProvider = cmbProvider.getValue() == null ? "GitHub" : cmbProvider.getValue();
        c.gitUser = txtGitUser.getText().trim();
        c.gitToken = pwGitToken.getText().trim();
        c.gitRepos = txtGitRepos.getText().trim();
        c.includeReviewerPrs = chkReviewer.isSelected();
        c.bitbucketEmail = txtBitbucketEmail.getText().trim();
        c.bitbucketToken = pwBitbucketToken.getText().trim();
        c.buildProvider = cmbBuildProvider.getValue() == null ? "GitHub Actions" : cmbBuildProvider.getValue();
        c.buildUrl = txtBuildUrl.getText().trim();
        c.buildToken = pwBuildToken.getText().trim();
        c.buildProjects = txtBuildProjects.getText().trim();
        c.googleCredentialsPath = txtCredentials.getText().trim();
        c.theme = ThemeManager.idOf(cmbTheme.getValue());
        c.themeSeed = seedHex();
        c.themeDark = chkDark.isSelected();
        return c;
    }

    private void refreshGoogleStatus() {
        GoogleCalendarService calendar = services.calendar();
        if (calendar.isConfigured()) {
            lblGoogleStatus.setText("Autenticada.");
        } else if (calendar.hasCredentialsFile()) {
            lblGoogleStatus.setText("credentials.json encontrado. Clique em 'Autenticar Google'.");
        } else {
            lblGoogleStatus.setText("Arquivo não encontrado: " + calendar.credentialsFile());
        }
    }

    private void close() {
        ((Stage) txtJiraDomain.getScene().getWindow()).close();
    }

    private static double parseDouble(String text, String field) {
        try {
            return Double.parseDouble(text.trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(field + " inválido: \"" + text + "\".");
        }
    }

    private static String nz(String value) {
        return value == null ? "" : value;
    }
}
