package com.neighbortrade.module.admin.repository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;
@Repository
public class AdminUserRepository {
    private final JdbcTemplate jdbc;
    public AdminUserRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public List<Map<String,Object>> users(String term,int offset,int size) {
        return jdbc.queryForList("SELECT u.id,u.username,u.display_name,u.status,u.created_at,(SELECT GROUP_CONCAT(r.role_code ORDER BY r.role_code) FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=u.id) AS role_codes FROM users u WHERE u.username LIKE ? OR u.display_name LIKE ? ORDER BY u.id DESC LIMIT ? OFFSET ?","%"+term+"%","%"+term+"%",size,offset);
    }
    public long count(String term) { return jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE username LIKE ? OR display_name LIKE ?",Long.class,"%"+term+"%","%"+term+"%"); }
    public int grant(long user,String role,long admin) { return jdbc.update("INSERT INTO user_roles(user_id,role_id,granted_by) SELECT ?,id,? FROM roles WHERE role_code=? AND NOT EXISTS (SELECT 1 FROM user_roles ur WHERE ur.user_id=? AND ur.role_id=roles.id)",user,admin,role,user); }
    public List<Map<String,Object>> audit(int offset,int size) { return jdbc.queryForList("SELECT * FROM audit_logs ORDER BY id DESC LIMIT ? OFFSET ?",size,offset); }
    public long auditCount() { return jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs",Long.class); }
    public List<Map<String,Object>> calendars() { return jdbc.queryForList("SELECT r.*,(SELECT COUNT(*) FROM business_calendar_dates d WHERE d.calendar_release_id=r.id) AS covered_days FROM business_calendar_releases r ORDER BY calendar_year"); }
    public void record(long id,long actor,long user,String role) { jdbc.update("INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary) VALUES (?,'ADMIN',?,'USER_ROLE_GRANTED','USER',?,?)",id,actor,user,"role="+role); }
}
