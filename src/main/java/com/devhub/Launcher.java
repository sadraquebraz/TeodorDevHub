package com.devhub;

import javafx.application.Application;

/**
 * Ponto de entrada da aplicação. Não estende Application para evitar o erro
 * "JavaFX runtime components are missing" ao executar o jar em classpath.
 */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        Application.launch(MainApp.class, args);
    }
}
