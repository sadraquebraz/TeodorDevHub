package com.devhub.model;

/**
 * Modelos de domínio. Mantidos como records num único arquivo para reduzir cerimônia;
 * cada record representa um dado exibido ou trafegado entre camadas.
 */
public final class Models {

    private Models() {
    }

    /** Tarefa do Jira atribuída ao usuário, com o tempo lançado por ele hoje. */
    public record TaskItem(String key, String summary, String status, long secondsToday) {
    }

    /** Issue retornada em buscas (inclusive de terceiros). */
    public record IssueRef(String key, String summary, String status, String assignee) {
    }

    /** Resultado do cálculo de horas lançadas hoje pelo usuário (todas as tarefas). */
    public record TodayWork(long totalSeconds, java.util.Map<String, Long> secondsByKey) {
    }

    /** Pedido de lançamento de horas. */
    public record WorkRequest(String key, long seconds, String description) {
    }

    public enum PrStatus {
        OPEN("Aberto"),
        APPROVED("Aprovado"),
        CHANGES_REQUESTED("Alterações solicitadas"),
        UPDATED("Atualizado, aguardando revisão"),
        CONFLICT("Conflito"),
        MERGED("Mergeado"),
        CLOSED("Fechado");

        private final String label;

        PrStatus(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum CiStatus {
        SUCCESS("Sucesso"),
        FAILURE("Falha"),
        PENDING("Em execução"),
        UNKNOWN("Sem CI");

        private final String label;

        CiStatus(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Último commit de um PR: data e autor. at = null quando a informação não está disponível. */
    public record CommitInfo(java.time.Instant at, String author) {
        public static final CommitInfo NONE = new CommitInfo(null, "");

        /** Converte data ISO 8601 (com Z ou com offset, ex.: +00:00); retorna null se inválida. */
        public static java.time.Instant parse(String iso) {
            if (iso == null || iso.isBlank()) {
                return null;
            }
            try {
                return java.time.OffsetDateTime.parse(iso).toInstant();
            } catch (java.time.format.DateTimeParseException e) {
                return null;
            }
        }
    }

    /**
     * Pull request aberto (criado por mim, ou com revisão solicitada a mim).
     * requestedBy: revisores que pediram alterações (vazio se ninguém pediu).
     */
    /**
     * Situação das threads de comentário de um PR. awaitingReply = há um comentário de revisor
     * (pedido de alteração ou pergunta) ainda sem resposta do autor. Sem pendência, mostra o último
     * par pedido/resposta, se houver.
     */
    public record ReplyStatus(boolean awaitingReply, String requestedBy, java.time.Instant requestedAt,
                              String requestText, java.time.Instant repliedAt, String replyText) {
        public static final ReplyStatus NONE = new ReplyStatus(false, "", null, "", null, "");
    }

    public record PullRequestItem(String repo, int number, String title, String branch, String author,
                                  PrStatus status, CiStatus ci, String url, CommitInfo lastCommit,
                                  String requestedBy, ReplyStatus reply) {
        public String key() {
            return repo + "#" + number;
        }
    }

    public enum BuildState {
        QUEUED("Na fila"),
        IN_PROGRESS("Gerando"),
        SUCCESS("Sucesso"),
        FAILURE("Falha"),
        UNKNOWN("Sem execuções");

        private final String label;

        BuildState(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Situação do build e da publicação de um aplicativo. runNumber 0 = nenhuma execução. */
    public record BuildItem(String project, String repo, String workflow, BuildState state, int runNumber,
                            String releaseTag, String runUrl) {
        public boolean published() {
            return releaseTag != null && !releaseTag.isBlank();
        }
    }

    public record AgendaEvent(String title, java.time.ZonedDateTime start, java.time.ZonedDateTime end,
                              String meetLink) {
    }

    /** Estado consolidado exibido no painel. */
    public record DashboardSnapshot(java.util.List<TaskItem> tasks, long todaySeconds,
                                    java.util.List<PullRequestItem> pullRequests,
                                    java.util.List<BuildItem> builds, java.util.List<AgendaEvent> agenda,
                                    java.util.List<String> errors, java.time.ZonedDateTime updatedAt) {
    }
}
