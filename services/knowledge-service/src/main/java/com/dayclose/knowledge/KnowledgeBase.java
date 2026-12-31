package com.dayclose.knowledge;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class KnowledgeBase {
    private final JdbcClient db;

    public KnowledgeBase(JdbcClient db) {
        this.db = db;
    }

    public record Source(UUID documentId, String title, String kind, int passage, String excerpt) {}

    @Transactional
    public void put(UUID tenant, UUID id, String kind, String title, String body) {
        db.sql("""
                INSERT INTO documents(tenant_id, id, kind, title, body) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (tenant_id, id) DO UPDATE SET kind = excluded.kind, title = excluded.title,
                    body = excluded.body, updated_at = now()
                """).params(tenant, id, kind, title, body).update();
        db.sql("DELETE FROM passages WHERE tenant_id = ? AND document_id = ?").params(tenant, id).update();
        int position = 0;
        for (String excerpt : split(body)) {
            db.sql("""
                    INSERT INTO passages(tenant_id, document_id, ordinal, excerpt, terms)
                    VALUES (?, ?, ?, ?, setweight(to_tsvector('english', ?), 'A')
                                     || setweight(to_tsvector('english', ?), 'B'))
                    """).params(tenant, id, ++position, excerpt, title, excerpt).update();
        }
    }

    static List<String> split(String body) {
        var chunks = new ArrayList<String>();
        for (String paragraph : body.strip().split("\\R\\s*\\R")) {
            String text = paragraph.strip();
            while (text.length() > 800) {
                int cut = text.lastIndexOf(' ', 800);
                if (cut < 400) cut = Character.isHighSurrogate(text.charAt(799)) ? 799 : 800;
                chunks.add(text.substring(0, cut));
                text = text.substring(cut).strip();
            }
            if (!text.isBlank()) chunks.add(text);
        }
        return chunks;
    }

    public List<Source> search(UUID tenant, String question, int limit) {
        return db.sql("""
                WITH query AS (SELECT plainto_tsquery('english', ?) AS terms)
                SELECT d.id, d.title, d.kind, p.ordinal, p.excerpt
                FROM passages p JOIN documents d ON (d.tenant_id, d.id) = (p.tenant_id, p.document_id)
                CROSS JOIN query q
                WHERE p.tenant_id = ? AND p.terms @@ q.terms
                ORDER BY ts_rank_cd(p.terms, q.terms) DESC, d.updated_at DESC, d.id, p.ordinal
                LIMIT ?
                """).params(question, tenant, limit).query((rs, row) -> new Source(
                        rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("kind"),
                        rs.getInt("ordinal"), rs.getString("excerpt"))).list();
    }

    public void remove(UUID tenant, UUID id) {
        db.sql("DELETE FROM documents WHERE tenant_id = ? AND id = ?").params(tenant, id).update();
    }
}
