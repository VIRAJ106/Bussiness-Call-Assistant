package com.dayclose.commitment.infra;

import com.dayclose.commitment.domain.Policy;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public class PolicyRepository {
    private final JdbcClient db;
    private final ObjectMapper mapper;

    public PolicyRepository(JdbcClient db, ObjectMapper mapper) {
        this.db = db;
        this.mapper = mapper;
    }

    public List<Policy> list(UUID tenant) {
        return db.sql("""
                SELECT * FROM policy_rules WHERE tenant_id = ?
                ORDER BY priority DESC, (action = 'require_approval') DESC, id
                """).param(tenant).query((rs, row) -> {
            try {
                return new Policy(rs.getObject("id", UUID.class), rs.getString("name"), rs.getInt("priority"),
                        rs.getBoolean("enabled"), mapper.readTree(rs.getString("conditions")), rs.getString("action"));
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalStateException("Invalid stored policy", e);
            }
        }).list();
    }

    public boolean save(UUID tenant, Policy rule) {
        return db.sql("""
                INSERT INTO policy_rules(id, tenant_id, name, priority, enabled, conditions, action)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?)
                ON CONFLICT (id) DO UPDATE SET name = excluded.name, priority = excluded.priority,
                  enabled = excluded.enabled, conditions = excluded.conditions, action = excluded.action
                WHERE policy_rules.tenant_id = excluded.tenant_id
                """).params(rule.id(), tenant, rule.name(), rule.priority(), rule.enabled(),
                rule.conditions().toString(), rule.action()).update() == 1;
    }

    public void remove(UUID tenant, UUID id) {
        db.sql("DELETE FROM policy_rules WHERE tenant_id = ? AND id = ?").params(tenant, id).update();
    }
}
