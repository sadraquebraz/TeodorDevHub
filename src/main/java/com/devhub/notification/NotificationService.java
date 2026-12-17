package com.devhub.notification;

import javafx.application.Platform;

import java.awt.AWTException;
import java.awt.CheckboxMenuItem;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Menu;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Notificações nativas do Windows (toast) com o nome "DEV HUB".
 *
 * O título do balão do TrayIcon vem do executável do Java (ex.: "Zulu Platform x64 Architecture"),
 * por isso os toasts são enviados via PowerShell com um AppUserModelID próprio ("DevHub.App"),
 * cujo nome de exibição é registrado em HKCU. Se o PowerShell falhar, cai para o balão da bandeja.
 *
 * Solicitações de alteração usam o cenário "urgent", que mantém o aviso na tela até o usuário fechar.
 */
public final class NotificationService {

    static final String APP_ID = "Teodor.App";
    static final String APP_NAME = "Teodor [DevHub]";

    private final Runnable onOpen;
    private final Runnable onExit;
    private final Runnable onRefresh;
    private final Runnable onSettings;
    private final Map<String, String> themes;
    private final Consumer<String> onTheme;
    private final List<CheckboxMenuItem> themeItems = new ArrayList<>();
    private TrayIcon trayIcon;

    /**
     * @param themes  id → nome de cada tema, na ordem do menu "Tema de cores" da bandeja
     * @param onTheme recebe o id do tema escolhido no menu da bandeja
     */
    public NotificationService(Runnable onOpen, Runnable onRefresh, Runnable onSettings, Runnable onExit,
                               Map<String, String> themes, Consumer<String> onTheme) {
        this.onOpen = onOpen;
        this.onRefresh = onRefresh;
        this.onSettings = onSettings;
        this.onExit = onExit;
        this.themes = themes;
        this.onTheme = onTheme;
        registerAppId();
        installTray();
    }

    /** Marca o tema atual no menu da bandeja (chamado também quando o tema muda pela tela de configurações). */
    public void markTheme(String id) {
        for (CheckboxMenuItem item : themeItems) {
            item.setState(item.getName().equals(id));
        }
    }

    public boolean isTrayAvailable() {
        return trayIcon != null;
    }

    /** Notificação comum (toast) com o nome DEV HUB. Não bloqueia a chamada. */
    public void show(String title, String message) {
        toast(title, message, false);
    }

    /** Notificação urgente: permanece na tela até o usuário fechar. Use para solicitações de alteração. */
    public void showUrgent(String title, String message) {
        toast(title, message, true);
    }

    public void dispose() {
        TrayIcon icon = trayIcon;
        if (icon != null && SystemTray.isSupported()) {
            SystemTray.getSystemTray().remove(icon);
        }
        trayIcon = null;
    }

    private void toast(String title, String message, boolean urgent) {
        String xml = "<toast" + (urgent ? " scenario=\"urgent\"" : "") + "><visual><binding template=\"ToastGeneric\">"
                + "<text>" + escape(title) + "</text><text>" + escape(message) + "</text>"
                + "</binding></visual><audio src=\"ms-winsoundevent:Notification.Reminder\"/></toast>";
        String script = "$null = [Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime];"
                + "$null = [Windows.Data.Xml.Dom.XmlDocument, Windows.Data.Xml.Dom.XmlDocument, ContentType = WindowsRuntime];"
                + "$doc = New-Object Windows.Data.Xml.Dom.XmlDocument;"
                + "$doc.LoadXml('" + xml + "');"
                + "$toast = [Windows.UI.Notifications.ToastNotification]::new($doc);"
                + "[Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier('" + APP_ID + "').Show($toast);";

        Thread worker = new Thread(() -> runPowerShell(script, title, message), "devhub-toast");
        worker.setDaemon(true);
        worker.start();
    }

    private void runPowerShell(String script, String title, String message) {
        String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
        try {
            Process process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encoded)
                    .redirectErrorStream(true)
                    .start();
            process.getInputStream().readAllBytes();
            if (process.waitFor() == 0) {
                return;
            }
        } catch (IOException e) {
            System.err.println("[DevHub] Falha ao enviar notificação: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        fallback(title, message);
    }

    /** Balão da bandeja, usado quando o toast do Windows não está disponível. */
    private void fallback(String title, String message) {
        TrayIcon icon = trayIcon;
        if (icon == null) {
            System.out.println("[DevHub] " + title + " — " + message);
            return;
        }
        icon.displayMessage(APP_NAME + " · " + title, message, TrayIcon.MessageType.INFO);
    }

    /** Registra o nome de exibição do AppUserModelID para os toasts aparecerem como "DEV HUB". */
    private static void registerAppId() {
        String key = "HKCU\\Software\\Classes\\AppUserModelId\\" + APP_ID;
        try {
            Process process = new ProcessBuilder("reg", "add", key, "/v", "DisplayName", "/t", "REG_SZ",
                    "/d", APP_NAME, "/f")
                    .redirectErrorStream(true)
                    .start();
            process.getInputStream().readAllBytes();
            process.waitFor();
        } catch (IOException e) {
            System.err.println("[DevHub] Não foi possível registrar o nome da notificação: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void installTray() {
        if (!SystemTray.isSupported()) {
            System.out.println("[DevHub] Bandeja do sistema não suportada; notificações irão para o console.");
            return;
        }
        try {
            PopupMenu menu = new PopupMenu();
            MenuItem open = new MenuItem("Abrir Teodor [DevHub]");
            open.addActionListener(e -> Platform.runLater(onOpen));
            MenuItem exit = new MenuItem("Sair");
            exit.addActionListener(e -> Platform.runLater(onExit));
            MenuItem refresh = new MenuItem("Atualizar agora");
            refresh.addActionListener(e -> Platform.runLater(onRefresh));
            MenuItem settings = new MenuItem("Configurações");
            settings.addActionListener(e -> Platform.runLater(onSettings));
            menu.add(open);
            menu.add(refresh);
            menu.add(settings);
            Menu colors = new Menu("Tema de cores");
            for (Map.Entry<String, String> theme : themes.entrySet()) {
                CheckboxMenuItem item = new CheckboxMenuItem(theme.getValue());
                item.setName(theme.getKey());
                item.addItemListener(e -> {
                    markTheme(theme.getKey());
                    Platform.runLater(() -> onTheme.accept(theme.getKey()));
                });
                themeItems.add(item);
                colors.add(item);
            }
            menu.add(colors);
            menu.addSeparator();
            menu.add(exit);

            TrayIcon icon = new TrayIcon(createIcon(), APP_NAME, menu);
            icon.setImageAutoSize(true);
            icon.addActionListener(e -> Platform.runLater(onOpen));
            SystemTray.getSystemTray().add(icon);
            trayIcon = icon;
        } catch (AWTException e) {
            System.err.println("[DevHub] Não foi possível adicionar ícone na bandeja: " + e.getMessage());
            trayIcon = null;
        }
    }

    static String escape(String text) {
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    /** Ícone do Teodor da bandeja; se o recurso não puder ser lido, desenha um ícone simples. */
    private static Image createIcon() {
        try (var in = NotificationService.class.getResourceAsStream("/img/teodor-icon-64.png")) {
            if (in != null) {
                BufferedImage logo = javax.imageio.ImageIO.read(in);
                if (logo != null) {
                    return logo;
                }
            }
        } catch (IOException e) {
            System.err.println("[DevHub] Não foi possível ler o ícone do Teodor: " + e.getMessage());
        }
        BufferedImage image = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0x4F8CFF));
        g.fillRoundRect(2, 2, 28, 28, 8, 8);
        g.setColor(Color.WHITE);
        g.fillOval(11, 11, 10, 10);
        g.dispose();
        return image;
    }
}
