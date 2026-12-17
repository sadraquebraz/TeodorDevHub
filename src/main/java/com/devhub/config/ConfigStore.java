package com.devhub.config;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Map;

/** Lê e grava o config.json em ~/.devhub. */
public class ConfigStore {

    private static final Path BASE_DIR = Paths.get(System.getProperty("user.home"), ".devhub");
    private static final Path FILE = BASE_DIR.resolve("config.json");
    private static final Path BACKUP = BASE_DIR.resolve("config.json.bak");

    private final ObjectMapper mapper = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    /** Pasta de dados do DevHub (config, tokens do Google, credentials.json). */
    public static Path baseDir() {
        return BASE_DIR;
    }

    public AppConfig load() {
        try {
            if (Files.exists(FILE)) {
                AppConfig loaded = mapper.readValue(FILE.toFile(), AppConfig.class);
                return loaded;
            }
        } catch (IOException e) {
            System.err.println("[DevHub] Não foi possível ler config.json: " + e.getMessage());
            // Guarda o arquivo ilegível antes de qualquer gravação: nada é perdido em silêncio.
            copyQuietly(FILE, BASE_DIR.resolve("config.json.corrupt-" + System.currentTimeMillis()));
        }
        return new AppConfig();
    }

    /**
     * Grava as configurações escolhidas pelo usuário (botão Salvar). A versão anterior vai para config.json.bak
     * antes da gravação. Só este método grava o arquivo inteiro.
     */
    public synchronized void save(AppConfig config) {
        try {
            Files.createDirectories(BASE_DIR);
            copyQuietly(FILE, BACKUP);
            mapper.writeValue(FILE.toFile(), config);
        } catch (IOException e) {
            throw new UncheckedIOException("Falha ao salvar config.json", e);
        }
    }

    /**
     * Atualiza somente o estado de notificações (lastStates) dentro do arquivo existente.
     * Não cria o arquivo e não substitui as configurações do usuário pelos valores em memória.
     */
    public synchronized void saveLastStates(Map<String, String> lastStates) {
        if (!Files.exists(FILE)) {
            return;
        }
        try {
            ObjectNode root = (ObjectNode) mapper.readTree(FILE.toFile());
            root.set("lastStates", mapper.valueToTree(lastStates));
            mapper.writeValue(FILE.toFile(), root);
        } catch (IOException | ClassCastException e) {
            System.err.println("[DevHub] Não foi possível atualizar o estado no config.json: " + e.getMessage());
        }
    }

    /**
     * Atualiza um único campo texto do config.json existente (ex.: tema escolhido na bandeja),
     * sem regravar as demais configurações. Não cria o arquivo.
     */
    public synchronized void saveField(String key, String value) {
        if (!Files.exists(FILE)) {
            return;
        }
        try {
            ObjectNode root = (ObjectNode) mapper.readTree(FILE.toFile());
            root.put(key, value);
            mapper.writeValue(FILE.toFile(), root);
        } catch (IOException | ClassCastException e) {
            System.err.println("[DevHub] Não foi possível atualizar " + key + " no config.json: " + e.getMessage());
        }
    }

    private static void copyQuietly(Path source, Path target) {
        try {
            if (Files.exists(source)) {
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            System.err.println("[DevHub] Não foi possível copiar " + source.getFileName() + ": " + e.getMessage());
        }
    }
}
