package com.devhub.service;

import com.devhub.model.Models.PrStatus;
import com.devhub.model.Models.PullRequestItem;

import java.util.List;

/** Contrato de um provedor de pull requests (GitHub ou Bitbucket Cloud). */
public interface PullRequestProvider {

    boolean isConfigured();

    /** Valida as credenciais. Retorna o nome do usuário autenticado. */
    String testConnection();

    /** PRs abertos criados por mim (ou com revisão solicitada a mim, se habilitado). */
    List<PullRequestItem> fetchOpenPullRequests();

    /** Estado final de um PR que saiu da lista de abertos: MERGED ou CLOSED. */
    PrStatus closedState(String repo, int number);
}
