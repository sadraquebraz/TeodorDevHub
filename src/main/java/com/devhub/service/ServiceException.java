package com.devhub.service;

/** Erro de integração (rede, HTTP, configuração ou autenticação) com mensagem apresentável ao usuário. */
public class ServiceException extends RuntimeException {

    public ServiceException(String message) {
        super(message);
    }

    public ServiceException(String message, Throwable cause) {
        super(message, cause);
    }
}
