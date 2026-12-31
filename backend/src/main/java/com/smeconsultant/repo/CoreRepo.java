package com.smeconsultant.repo;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.smeconsultant.repo.Rows.*;

@Repository
public class CoreRepo {

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate np;

    public CoreRepo(JdbcClient jdbc, NamedParameterJdbcTemplate np) {
        this.jdbc = jdbc;
        this.np = np;
    }

    // ---- users ----
    public Optional<UserRow> findUser(String username) {
        return jdbc.sql("SELECT id, username, password_hash AS passwordHash, display_name AS displayName, role, org_name AS orgName, enabled FROM sys_user WHERE username = ?")
                .param(username)
                .query(UserRow.class)
                .optional();
    }

    public long countUsers() {
        Long n = jdbc.sql("SELECT COUNT(*) FROM sys_user").query(Long.class).single();
        return n == null ? 0 : n;
    }

    public void insertUser(String username, String hash, String displayName, String role, String orgName) {
        jdbc.sql("INSERT INTO sys_user (username, password_hash, display_name, role, org_name) VALUES (?,?,?,?,?)")
                .param(username).param(hash).param(displayName).param(role).param(orgName).update();
    }

    public List<Map<String, Object>> listUsers() {
        return jdbc.sql("SELECT id, username, display_name AS displayName, role, org_name AS orgName, created_at AS createdAt FROM sys_user ORDER BY id")
                .query().listOfRows();
    }

    public Optional<UserRow> findUserById(long id) {
        return jdbc.sql("SELECT id, username, password_hash AS passwordHash, display_name AS displayName, role, org_name AS orgName, enabled FROM sys_user WHERE id = ?")
                .param(id).query(UserRow.class).optional();
    }

    // ---- policy projects ----
    public List<PolicyRow> listPolicies() {
        return jdbc.sql("SELECT id, code, name, type, region, start_date AS startDate, end_date AS endDate, description FROM policy_project ORDER BY id DESC")
                .query(PolicyRow.class).list();
    }

    public Optional<PolicyRow> findPolicy(long id) {
        return jdbc.sql("SELECT id, code, name, type, region, start_date AS startDate, end_date AS endDate, description FROM policy_project WHERE id = ?")
                .param(id).query(PolicyRow.class).optional();
    }

    public Optional<PolicyRow> findPolicyByName(String keyword) {
        return jdbc.sql("""
                SELECT id, code, name, type, region, start_date AS startDate, end_date AS endDate, description
                FROM policy_project WHERE name LIKE ? ORDER BY id DESC LIMIT 1
                """).param("%" + keyword + "%").query(PolicyRow.class).optional();
    }

    public Optional<PolicyRow> findPolicyByCode(String code) {
        return jdbc.sql("""
                SELECT id, code, name, type, region, start_date AS startDate, end_date AS endDate, description
                FROM policy_project WHERE code = ? LIMIT 1
                """).param(code).query(PolicyRow.class).optional();
    }

    public long insertPolicy(String code, String name, String type, String region,
                             LocalDate start, LocalDate end, String description, Long userId) {
        return KeyGen.insert(np, """
                INSERT INTO policy_project (code, name, type, region, start_date, end_date, description, created_by)
                VALUES (:code, :name, :type, :region, :start, :end, :description, :userId)
                """, new MapSqlParameterSource().addValue("code", code).addValue("name", name).addValue("type", type).addValue("region", region).addValue("start", start).addValue("end", end).addValue("description", description).addValue("userId", userId));
    }

    // ---- enterprise ----
    public Optional<Long> findEnterpriseByName(String name) {
        return jdbc.sql("SELECT id FROM enterprise WHERE name = ?").param(name).query(Long.class).optional();
    }

    public long insertEnterprise(String name, String industry, String address, Long userId) {
        return KeyGen.insert(np, "INSERT INTO enterprise (name, industry, address, created_by) VALUES (:name, :industry, :address, :userId)",
                new MapSqlParameterSource().addValue("name", name).addValue("industry", industry).addValue("address", address).addValue("userId", userId));
    }

    public Optional<EnterpriseRow> getEnterprise(long id) {
        return jdbc.sql("SELECT id, name, credit_code AS creditCode, industry, employee_count AS employeeCount, annual_output AS annualOutput, province, city, district, address, contact_name AS contactName, contact_phone AS contactPhone FROM enterprise WHERE id = ?")
                .param(id).query(EnterpriseRow.class).optional();
    }

    public void updateEnterprise(long id, String name, String creditCode, String industry,
                                 Integer employees, String annualOutput, String address,
                                 String contactName, String contactPhone) {
        jdbc.sql("""
                UPDATE enterprise SET name = COALESCE(?, name), credit_code = ?,
                  industry = COALESCE(?, industry), employee_count = ?, annual_output = ?,
                  address = COALESCE(?, address),
                  contact_name = COALESCE(?, contact_name),
                  contact_phone = COALESCE(?, contact_phone)
                WHERE id = ?
                """)
                .param(name).param(creditCode).param(industry).param(employees)
                .param(annualOutput).param(address).param(contactName).param(contactPhone)
                .param(id).update();
    }

    public void updateCreditCode(long enterpriseId, String creditCode) {
        jdbc.sql("UPDATE enterprise SET credit_code = ? WHERE id = ?").param(creditCode).param(enterpriseId).update();
    }

    // ---- enterprise project ----
    public long insertEp(long enterpriseId, long policyId, LocalDate surveyDate, Long userId) {
        return KeyGen.insert(np, """
                INSERT INTO enterprise_project (enterprise_id, policy_project_id, survey_date, created_by)
                VALUES (:entId, :polId, :surveyDate, :userId)
                """, new MapSqlParameterSource().addValue("entId", enterpriseId).addValue("polId", policyId).addValue("surveyDate", surveyDate == null ? null : java.sql.Date.valueOf(surveyDate)).addValue("userId", userId));
    }

    public Optional<EpRow> getEp(long id) {
        return jdbc.sql("""
                SELECT id, enterprise_id AS enterpriseId, policy_project_id AS policyProjectId,
                       survey_date AS surveyDate, digital_stage AS digitalStage, willingness,
                       priority, existing_system AS existingSystem,
                       screening_conclusion AS screeningConclusion, diagnosis_level AS diagnosisLevel,
                       created_at AS createdAt
                FROM enterprise_project WHERE id = ?
                """).param(id).query(EpRow.class).optional();
    }

    public void updateScreeningFields(long epId, LocalDate surveyDate, String digitalStage,
                                      String willingness, String priority, String existingSystem,
                                      String conclusion) {
        jdbc.sql("""
                UPDATE enterprise_project SET
                  survey_date = COALESCE(?, survey_date),
                  digital_stage = COALESCE(?, digital_stage),
                  willingness = COALESCE(?, willingness),
                  priority = COALESCE(?, priority),
                  existing_system = COALESCE(?, existing_system),
                  screening_conclusion = COALESCE(?, screening_conclusion)
                WHERE id = ?
                """).param(surveyDate).param(digitalStage).param(willingness).param(priority)
                .param(existingSystem).param(conclusion).param(epId).update();
    }

    public void setDiagnosisLevel(long epId, String level) {
        jdbc.sql("UPDATE enterprise_project SET diagnosis_level = ? WHERE id = ?").param(level).param(epId).update();
    }

    public List<EpListRow> listEps(String status, String policyType, String q, long offset, int size) {
        StringBuilder sql = new StringBuilder("""
                SELECT ep.id, e.name AS enterpriseName, e.credit_code AS creditCode, e.industry,
                       p.name AS policyName, p.type AS policyType, st.status,
                       ep.screening_conclusion AS screeningConclusion, ep.survey_date AS surveyDate,
                       ep.diagnosis_level AS diagnosisLevel, ep.created_at AS createdAt
                FROM enterprise_project ep
                JOIN enterprise e ON e.id = ep.enterprise_id
                JOIN policy_project p ON p.id = ep.policy_project_id
                JOIN v_ep_status st ON st.enterprise_project_id = ep.id
                WHERE 1=1
                """);
        if (status != null && !status.isBlank()) sql.append(" AND st.status = :status ");
        if (policyType != null && !policyType.isBlank()) sql.append(" AND p.type = :ptype ");
        if (q != null && !q.isBlank()) sql.append(" AND (e.name LIKE :q OR e.credit_code LIKE :q) ");
        sql.append(" ORDER BY ep.id DESC LIMIT :limit OFFSET :offset ");
        var spec = jdbc.sql(sql.toString())
                .param("limit", size).param("offset", offset);
        if (status != null && !status.isBlank()) spec = spec.param("status", status);
        if (policyType != null && !policyType.isBlank()) spec = spec.param("ptype", policyType);
        if (q != null && !q.isBlank()) spec = spec.param("q", "%" + q + "%");
        return spec.query(EpListRow.class).list();
    }

    public long countEps(String status, String policyType, String q) {
        StringBuilder sql = new StringBuilder("""
                SELECT COUNT(*) FROM enterprise_project ep
                JOIN enterprise e ON e.id = ep.enterprise_id
                JOIN policy_project p ON p.id = ep.policy_project_id
                JOIN v_ep_status st ON st.enterprise_project_id = ep.id
                WHERE 1=1
                """);
        if (status != null && !status.isBlank()) sql.append(" AND st.status = :status ");
        if (policyType != null && !policyType.isBlank()) sql.append(" AND p.type = :ptype ");
        if (q != null && !q.isBlank()) sql.append(" AND (e.name LIKE :q OR e.credit_code LIKE :q) ");
        var spec = jdbc.sql(sql.toString());
        if (status != null && !status.isBlank()) spec = spec.param("status", status);
        if (policyType != null && !policyType.isBlank()) spec = spec.param("ptype", policyType);
        if (q != null && !q.isBlank()) spec = spec.param("q", "%" + q + "%");
        Long n = spec.query(Long.class).single();
        return n == null ? 0 : n;
    }

    /** 按名称/信用代码模糊查询企业-项目（含状态），供智能体工具使用。 */
    public List<EnterpriseHitRow> searchEnterprises(String keyword, int limit) {
        return jdbc.sql("""
                SELECT ep.id AS epId, e.id AS enterpriseId, e.name AS enterpriseName,
                       e.credit_code AS creditCode, e.industry, p.name AS policyName, st.status,
                       ep.screening_conclusion AS screeningConclusion, ep.survey_date AS surveyDate,
                       ep.diagnosis_level AS diagnosisLevel, ep.existing_system AS existingSystem
                FROM enterprise_project ep
                JOIN enterprise e ON e.id = ep.enterprise_id
                JOIN policy_project p ON p.id = ep.policy_project_id
                JOIN v_ep_status st ON st.enterprise_project_id = ep.id
                WHERE e.name LIKE ? OR e.credit_code LIKE ?
                ORDER BY ep.id DESC LIMIT ?
                """).param("%" + keyword + "%").param("%" + keyword + "%").param(limit)
                .query(EnterpriseHitRow.class).list();
    }
}
