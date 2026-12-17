package com.devhub.service;

import com.devhub.config.AppConfig;
import com.devhub.config.ConfigStore;
import com.devhub.model.Models.AgendaEvent;
import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.extensions.jetty.auth.oauth2.LocalServerReceiver;
import com.google.api.client.extensions.java6.auth.oauth2.AuthorizationCodeInstalledApp;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.googleapis.auth.oauth2.GoogleClientSecrets;
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.JsonFactory;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.util.DateTime;
import com.google.api.client.util.store.FileDataStoreFactory;
import com.google.api.services.calendar.Calendar;
import com.google.api.services.calendar.CalendarScopes;
import com.google.api.services.calendar.model.Event;
import com.google.api.services.calendar.model.Events;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Google Calendar API v3 com OAuth 2.0 (aplicativo instalado / desktop).
 * Na primeira autenticação abre o navegador; o token fica em ~/.devhub/google-tokens.
 */
public class GoogleCalendarService {

    private static final String APP_NAME = "Teodor";
    private static final String USER_ID = "user";
    private static final int CALLBACK_PORT = 8888;
    private static final JsonFactory JSON = GsonFactory.getDefaultInstance();
    private static final List<String> SCOPES = List.of(CalendarScopes.CALENDAR_READONLY);
    private static final Pattern URL_PATTERN = Pattern.compile("https?://\\S+");

    private final Path credentialsFile;
    private final Path tokensDir;

    public GoogleCalendarService(AppConfig cfg) {
        String custom = cfg.googleCredentialsPath == null ? "" : cfg.googleCredentialsPath.trim();
        this.credentialsFile = custom.isEmpty()
                ? ConfigStore.baseDir().resolve("credentials.json")
                : Path.of(custom);
        this.tokensDir = ConfigStore.baseDir().resolve("google-tokens");
    }

    /** Configurado = arquivo credentials.json existe e a conta já foi autorizada. */
    public boolean isConfigured() {
        return Files.exists(credentialsFile) && Files.exists(tokensDir.resolve(USER_ID));
    }

    public boolean hasCredentialsFile() {
        return Files.exists(credentialsFile);
    }

    public Path credentialsFile() {
        return credentialsFile;
    }

    /** Fluxo OAuth bloqueante: abre o navegador para o usuário consentir. Chamar fora da thread de UI. */
    public void authorize() {
        if (!hasCredentialsFile()) {
            throw new ServiceException("Arquivo de credenciais não encontrado: " + credentialsFile);
        }
        try {
            NetHttpTransport transport = GoogleNetHttpTransport.newTrustedTransport();
            LocalServerReceiver receiver = new LocalServerReceiver.Builder().setPort(CALLBACK_PORT).build();
            new AuthorizationCodeInstalledApp(flow(transport), receiver).authorize(USER_ID);
        } catch (IOException | GeneralSecurityException e) {
            throw new ServiceException("Falha na autenticação Google: " + e.getMessage(), e);
        }
    }

    /** Eventos de hoje (fuso local), ordenados por início. Ignora eventos de dia inteiro. */
    public List<AgendaEvent> todayEvents() {
        if (!isConfigured()) {
            return List.of();
        }
        try {
            NetHttpTransport transport = GoogleNetHttpTransport.newTrustedTransport();
            Credential credential = flow(transport).loadCredential(USER_ID);
            if (credential == null) {
                throw new ServiceException("Conta Google não autenticada. Use 'Autenticar Google' nas Configurações.");
            }
            Calendar service = new Calendar.Builder(transport, JSON, credential).setApplicationName(APP_NAME).build();

            ZonedDateTime startOfDay = LocalDate.now().atStartOfDay(ZoneId.systemDefault());
            ZonedDateTime endOfDay = startOfDay.plusDays(1);
            Events events = service.events().list("primary")
                    .setTimeMin(new DateTime(startOfDay.toInstant().toEpochMilli()))
                    .setTimeMax(new DateTime(endOfDay.toInstant().toEpochMilli()))
                    .setSingleEvents(true)
                    .setOrderBy("startTime")
                    .execute();

            List<AgendaEvent> agenda = new ArrayList<>();
            if (events.getItems() == null) {
                return agenda;
            }
            for (Event event : events.getItems()) {
                if (event.getStart() == null || event.getStart().getDateTime() == null) {
                    continue;
                }
                ZonedDateTime start = toZoned(event.getStart().getDateTime());
                ZonedDateTime end = event.getEnd() != null && event.getEnd().getDateTime() != null
                        ? toZoned(event.getEnd().getDateTime())
                        : start;
                String link = event.getHangoutLink() != null ? event.getHangoutLink() : extractLink(event.getLocation());
                String title = event.getSummary() == null ? "(sem título)" : event.getSummary();
                agenda.add(new AgendaEvent(title, start, end, link));
            }
            return agenda;
        } catch (IOException | GeneralSecurityException e) {
            throw new ServiceException("Falha ao consultar o Google Calendar: " + e.getMessage(), e);
        }
    }

    private GoogleAuthorizationCodeFlow flow(NetHttpTransport transport) throws IOException {
        GoogleClientSecrets secrets;
        try (Reader reader = new InputStreamReader(Files.newInputStream(credentialsFile), StandardCharsets.UTF_8)) {
            secrets = GoogleClientSecrets.load(JSON, reader);
        }
        return new GoogleAuthorizationCodeFlow.Builder(transport, JSON, secrets, SCOPES)
                .setDataStoreFactory(new FileDataStoreFactory(tokensDir.toFile()))
                .setAccessType("offline")
                .build();
    }

    private static ZonedDateTime toZoned(DateTime dateTime) {
        return Instant.ofEpochMilli(dateTime.getValue()).atZone(ZoneId.systemDefault());
    }

    private static String extractLink(String location) {
        if (location == null) {
            return null;
        }
        Matcher m = URL_PATTERN.matcher(location);
        return m.find() ? m.group() : null;
    }
}
