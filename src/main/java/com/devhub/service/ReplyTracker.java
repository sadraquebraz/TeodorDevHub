package com.devhub.service;

import com.devhub.model.Models.ReplyStatus;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Descobre se um PR tem pedidos de alteração (ou perguntas de revisores) sem resposta do autor.
 *
 * <p>Regras:
 * <ul>
 *   <li>Comentários são agrupados em threads pelo comentário raiz (seguindo o campo parent).</li>
 *   <li>Uma thread está pendente quando seu último comentário não é do autor do PR.</li>
 *   <li>Se houver thread pendente, mostra a mais recente; a resposta exibida é a última do autor
 *       nessa thread antes do pedido, para dar contexto.</li>
 *   <li>Sem pendências, mostra a última resposta do autor e o pedido que ela respondeu.</li>
 * </ul>
 * Comentários apagados e sem data devem ser removidos antes de chamar {@link #analyze}.
 */
public final class ReplyTracker {

    /** Tamanho máximo do texto guardado (o tooltip mostra o texto completo até este limite). */
    public static final int TEXT_LIMIT = 400;

    private ReplyTracker() {
    }

    /** Um comentário já normalizado. parentId <= 0 significa comentário raiz. */
    public record Comment(long id, long parentId, String authorUuid, String authorName, Instant at, String text) {
    }

    public static ReplyStatus analyze(List<Comment> comments, String prAuthorUuid) {
        Map<Long, Comment> byId = new HashMap<>();
        for (Comment c : comments) {
            byId.put(c.id(), c);
        }
        Map<Long, List<Comment>> threads = new HashMap<>();
        for (Comment c : comments) {
            threads.computeIfAbsent(rootOf(c, byId), k -> new ArrayList<>()).add(c);
        }
        for (List<Comment> thread : threads.values()) {
            thread.sort(Comparator.comparing(Comment::at));
        }

        // 1) Threads cujo último comentário é de um revisor: pendência.
        Comment pendingRequest = null;
        List<Comment> pendingThread = null;
        for (List<Comment> thread : threads.values()) {
            Comment last = thread.get(thread.size() - 1);
            if (!isAuthor(last, prAuthorUuid) && (pendingRequest == null || last.at().isAfter(pendingRequest.at()))) {
                pendingRequest = last;
                pendingThread = thread;
            }
        }
        if (pendingRequest != null) {
            Comment reply = lastAuthorBefore(pendingThread, pendingRequest, prAuthorUuid);
            return build(true, pendingRequest, reply);
        }

        // 2) Sem pendência: a resposta mais recente do autor e o pedido que ela respondeu.
        Comment latestReply = null;
        List<Comment> replyThread = null;
        for (List<Comment> thread : threads.values()) {
            for (Comment c : thread) {
                if (isAuthor(c, prAuthorUuid) && (latestReply == null || c.at().isAfter(latestReply.at()))) {
                    latestReply = c;
                    replyThread = thread;
                }
            }
        }
        if (latestReply == null) {
            return ReplyStatus.NONE;
        }
        Comment request = null;
        for (Comment c : replyThread) {
            if (!isAuthor(c, prAuthorUuid) && c.at().isBefore(latestReply.at())) {
                request = c;
            }
        }
        return build(false, request, latestReply);
    }

    private static ReplyStatus build(boolean awaiting, Comment request, Comment reply) {
        return new ReplyStatus(
                awaiting,
                request == null ? "" : request.authorName(),
                request == null ? null : request.at(),
                request == null ? "" : truncate(request.text()),
                reply == null ? null : reply.at(),
                reply == null ? "" : truncate(reply.text()));
    }

    private static Comment lastAuthorBefore(List<Comment> thread, Comment request, String prAuthorUuid) {
        Comment found = null;
        for (Comment c : thread) {
            if (isAuthor(c, prAuthorUuid) && c.at().isBefore(request.at())) {
                found = c;
            }
        }
        return found;
    }

    private static boolean isAuthor(Comment c, String prAuthorUuid) {
        return prAuthorUuid != null && !prAuthorUuid.isBlank() && prAuthorUuid.equals(c.authorUuid());
    }

    /** Sobe pela cadeia de parents até o comentário raiz (com limite, para não travar em dados inconsistentes). */
    private static long rootOf(Comment c, Map<Long, Comment> byId) {
        Comment current = c;
        for (int i = 0; i < 100 && current.parentId() > 0; i++) {
            Comment parent = byId.get(current.parentId());
            if (parent == null) {
                break;
            }
            current = parent;
        }
        return current.id();
    }

    static String truncate(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.strip();
        return trimmed.length() <= TEXT_LIMIT ? trimmed : trimmed.substring(0, TEXT_LIMIT - 1) + "…";
    }
}
