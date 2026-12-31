package com.dayclose.notification.infra;

import com.dayclose.notification.domain.Notification;
import com.dayclose.notification.domain.NotificationChannel;
import com.dayclose.notification.domain.NotificationStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class NotificationRepository {

    private final JdbcClient jdbcClient;

    public NotificationRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public Long create(UUID tenantId, String recipient, NotificationChannel channel,
                      String templateId, String templateData, String messageBody,
                      int priority, Instant scheduledAt) {
        return jdbcClient.sql("""
                INSERT INTO notifications (tenant_id, recipient, channel, template_id,
                                          template_data, message_body, priority, scheduled_at)
                VALUES (:tenant_id, :recipient, :channel, :template_id,
                        CAST(:template_data AS jsonb), :message_body, :priority, :scheduled_at)
                RETURNING id
                """)
                .param("tenant_id", tenantId)
                .param("recipient", recipient)
                .param("channel", channel.toDbValue())
                .param("template_id", templateId)
                .param("template_data", templateData)
                .param("message_body", messageBody)
                .param("priority", priority)
                .param("scheduled_at", java.sql.Timestamp.from(scheduledAt))
                .query(Long.class)
                .single();
    }

    public List<Notification> list(UUID tenant) {
        return jdbcClient.sql("SELECT * FROM notifications WHERE tenant_id = ? ORDER BY id DESC LIMIT 100")
                .param(tenant).query(this::map).list();
    }

    /** Claim one due row in a single statement. A crashed worker's lease expires after five minutes. */
    public java.util.Optional<Notification> claim(UUID claimId) {
        return jdbcClient.sql("""
                UPDATE notifications SET status = 'sending', claimed_at = now(), claim_id = ?
                WHERE id = (
                    SELECT id FROM notifications
                    WHERE (status = 'pending' AND scheduled_at <= now())
                       OR (status = 'sending' AND (claimed_at IS NULL OR claimed_at < now() - interval '5 minutes'))
                    ORDER BY priority DESC, scheduled_at, id
                    LIMIT 1 FOR UPDATE SKIP LOCKED
                ) RETURNING *
                """).param(claimId).query(this::map).optional();
    }

    private Notification map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new Notification(
                rs.getLong("id"),
                (UUID) rs.getObject("tenant_id"),
                rs.getString("recipient"),
                NotificationChannel.fromString(rs.getString("channel")),
                rs.getString("template_id"),
                rs.getString("template_data"),
                rs.getString("message_body"),
                NotificationStatus.fromString(rs.getString("status")),
                rs.getInt("priority"),
                rs.getTimestamp("scheduled_at").toInstant(),
                rs.getTimestamp("sent_at") != null ? rs.getTimestamp("sent_at").toInstant() : null,
                rs.getString("failed_reason"),
                rs.getInt("retry_count"),
                rs.getInt("max_retries")
        );
    }

    public void finish(UUID claimId, long id, boolean success) {
        jdbcClient.sql("""
                UPDATE notifications
                SET status = CASE WHEN :sent THEN 'sent'
                                  WHEN retry_count + 1 >= max_retries THEN 'failed' ELSE 'pending' END,
                    sent_at = CASE WHEN :sent THEN now() END,
                    retry_count = retry_count + CASE WHEN :sent THEN 0 ELSE 1 END,
                    scheduled_at = CASE WHEN :sent THEN scheduled_at
                                    ELSE now() + interval '5 seconds' * power(2, retry_count) END,
                    failed_reason = CASE WHEN :sent THEN NULL ELSE 'Provider rejected delivery' END,
                    claimed_at = NULL, claim_id = NULL
                WHERE id = :id AND claim_id = :claim_id
                """).param("sent", success).param("id", id).param("claim_id", claimId).update();
    }
}
