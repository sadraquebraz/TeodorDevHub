package com.devhub.service;

import com.devhub.model.Models.BuildItem;

import java.util.List;

/** Contrato de um servidor de build (GitHub Actions ou TeamCity). */
public interface BuildProvider {

    boolean isConfigured();

    /** Erro de formato da lista de projetos, para exibir no painel (null se válida). */
    String projectsError();

    /** Valida o acesso ao servidor. Retorna um texto identificando a conexão. */
    String testConnection();

    /** Situação de geração e publicação de cada aplicativo configurado. */
    List<BuildItem> fetchAll();
}
