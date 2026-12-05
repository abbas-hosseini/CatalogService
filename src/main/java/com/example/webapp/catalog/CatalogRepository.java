package com.example.webapp.catalog;

import com.github.mfathi91.time.PersianDate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

@Repository
public class CatalogRepository {
    private final NamedParameterJdbcTemplate jdbc;
    private final EmployeeAssessmentScores assessmentScores;

    public CatalogRepository(NamedParameterJdbcTemplate jdbc, EmployeeAssessmentScores assessmentScores) {
        this.jdbc = jdbc;
        this.assessmentScores = assessmentScores;
    }

    public List<Map<String, Object>> list(Catalog catalog) {
        var rows = jdbc.query("SELECT * FROM " + catalog.table + " ORDER BY id DESC", this::mapRow);
        if (catalog == Catalog.EMPLOYEES) {
            assessmentScores.populate(rows);
            populateExperienceYears(rows);
        }
        return rows;
    }

    public List<Map<String, Object>> employeeScores(long employeeId) {
        return jdbc.query("SELECT * FROM employee_scores WHERE employee_id = :employeeId ORDER BY id DESC",
            Map.of("employeeId", employeeId), this::mapRow);
    }

    public List<Map<String, Object>> employeeSearchCandidates(EmployeeSearchRequest request, Integer targetLevel) {
        var conditions = new ArrayList<String>();
        var parameters = new MapSqlParameterSource();
        if (request.specialityId() != null) {
            conditions.add("e.speciality_id = :speciality");parameters.addValue("speciality", request.specialityId());
        }
        if (targetLevel != null) {
            conditions.add("e.grade IN (SELECT id FROM organizational_levels WHERE level IN (:targetLevel, :lowerLevel))");
            parameters.addValue("targetLevel", targetLevel).addValue("lowerLevel", targetLevel - 1);
        }
        if (request.gender() != null) {
            conditions.add("e.gender = :gender");parameters.addValue("gender", request.gender());
        }
        if (request.educationLevel() != null) {
            conditions.add("e.education_level = :education");parameters.addValue("education", request.educationLevel());
        }
        if (request.marineExperienceMin() != null) {
            conditions.add("e.marine_experience >= :marine");parameters.addValue("marine", request.marineExperienceMin());
        }
        if (request.marineExperienceMax() != null) {
            conditions.add("e.marine_experience <= :marineMax");parameters.addValue("marineMax", request.marineExperienceMax());
        }
        return jdbc.query("SELECT e.* FROM employees e" + (conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions))
            + " ORDER BY e.personnel_code, e.id", parameters, this::mapRow);
    }

    public Map<String, Object> find(Catalog catalog, long id) {
        var rows = jdbc.query("SELECT * FROM " + catalog.table + " WHERE id = :id", Map.of("id", id), this::mapRow);
        if (catalog == Catalog.EMPLOYEES) {
            assessmentScores.populate(rows);
            populateExperienceYears(rows);
        }
        if (rows.isEmpty()) throw new CatalogException(404, "Record not found.");
        return rows.getFirst();
    }

    private void populateExperienceYears(List<Map<String, Object>> employees) {
        var today = PersianDate.fromGregorian(LocalDate.now(ZoneId.of("Asia/Tehran")));
        for (var employee : employees) {
            Integer workExperience = fullYears((String) employee.get("startDate"), today);
            BigDecimal marine = (BigDecimal) employee.get("marineExperience");
            if (workExperience == null) { employee.put("experienceYears", null); continue; }
            if (marine == null) marine = BigDecimal.ZERO;
            BigDecimal experience = BigDecimal.valueOf(workExperience)
                .add(marine.multiply(new BigDecimal("1.5"))).setScale(2, RoundingMode.HALF_UP);
            employee.put("experienceYears", experience);
        }
    }
    private static Integer fullYears(String date, PersianDate today) {
        if (date == null) return null;
        try {
            var start = PersianDate.parse(date);
            if (start.toGregorian().isAfter(today.toGregorian())) return null;
            int years = today.getYear() - start.getYear();
            if (today.getMonthValue() < start.getMonthValue() ||
                today.getMonthValue() == start.getMonthValue() && today.getDayOfMonth() < start.getDayOfMonth()) years--;
            return years;
        } catch (IllegalArgumentException | java.time.DateTimeException exception) {
            return null;
        }
    }

    private Map<String, Object> mapRow(ResultSet rs, int rowNum) throws SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        var meta = rs.getMetaData();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            String column = meta.getColumnName(i).toLowerCase(Locale.ROOT);
            StringBuilder key = new StringBuilder();
            boolean uppercase = false;
            for (char c : column.toCharArray()) {
                if (c == '_') { uppercase = true; }
                else { key.append(uppercase ? Character.toUpperCase(c) : c); uppercase = false; }
            }
            Object value = rs.getObject(i);
            if (value instanceof Date date) {
                if (column.equals("birth_date") || column.equals("hire_date")) {
                    var jalali = PersianDate.fromGregorian(date.toLocalDate());
                    value = String.format(Locale.ROOT, "%04d-%02d-%02d", jalali.getYear(), jalali.getMonthValue(), jalali.getDayOfMonth());
                } else value = date.toLocalDate().toString();
            }
            row.put(key.toString(), value);
        }
        return row;
    }

    public long count(Catalog catalog) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + catalog.table, Map.of(), Long.class);
    }

    public boolean exists(Catalog catalog, Long id) {
        return id != null && jdbc.queryForObject("SELECT COUNT(*) FROM " + catalog.table + " WHERE id = :id",
            Map.of("id", id), Integer.class) > 0;
    }

    public Set<String> existingPersonnelCodes(Collection<String> codes) {
        if (codes.isEmpty()) return Set.of();
        return new HashSet<>(jdbc.queryForList("SELECT personnel_code FROM employees WHERE personnel_code IN (:codes)",
            Map.of("codes", codes), String.class));
    }

    public Long parent(Catalog catalog, long id) {
        return jdbc.queryForObject("SELECT parent_id FROM " + catalog.table + " WHERE id = :id", Map.of("id", id), Long.class);
    }

    public Long jobCompany(long id) {
        return jdbc.queryForObject("SELECT company_id FROM jobs WHERE id = :id", Map.of("id", id), Long.class);
    }

    public boolean hasJobChildrenInOtherCompanies(long jobId, long companyId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM jobs WHERE parent_id = :jobId AND company_id <> :companyId",
            Map.of("jobId", jobId, "companyId", companyId), Integer.class) > 0;
    }

    public boolean hasJobPositionsInOtherCompanies(long jobId, long companyId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM employee_positions WHERE job_id = :jobId AND company_id <> :companyId",
            Map.of("jobId", jobId, "companyId", companyId), Integer.class) > 0;
    }

    // Column names are supplied only by the service, never by request parameters.
    public long save(Catalog catalog, Long id, Map<String, Object> fields) {
        var params = new MapSqlParameterSource(fields);
        if (id != null) {
            String assignments = fields.keySet().stream().map(k -> k + " = :" + k).collect(Collectors.joining(", "));
            int updated = jdbc.update("UPDATE " + catalog.table + " SET " + assignments + " WHERE id = :id", params.addValue("id", id));
            if (updated == 0) throw new CatalogException(404, "Record not found.");
            return id;
        }
        String columns = String.join(", ", fields.keySet());
        String values = fields.keySet().stream().map(k -> ":" + k).collect(Collectors.joining(", "));
        var keys = new GeneratedKeyHolder();
        jdbc.update("INSERT INTO " + catalog.table + " (" + columns + ") VALUES (" + values + ")", params, keys, new String[]{"id"});
        return Objects.requireNonNull(keys.getKey()).longValue();
    }

    public void delete(Catalog catalog, long id) {
        if (jdbc.update("DELETE FROM " + catalog.table + " WHERE id = :id", Map.of("id", id)) == 0)
            throw new CatalogException(404, "Record not found.");
    }

    public void lockTree(Catalog catalog) {
        // Serialize tree mutations, including simultaneous moves of two existing nodes.
        jdbc.query("SELECT id FROM " + catalog.table + " ORDER BY id FOR UPDATE", (rs, n) -> rs.getLong(1));
    }
}
