package com.claimguard.security;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

@Service
public class Directory implements ApplicationRunner {
    public record Profile(String id, String username, String name, String department, String role,
                          boolean active, int revision) {}
    public record Change(String username, String name, String department, String role,
                         String password, boolean active, int revision) {}
    private static final Set<String> ROLES = Set.of("EMPLOYEE","MANAGER","FINANCE","DIRECTOR","ADMIN");
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final String dummy = encoder.encode(UUID.randomUUID().toString());
    private final JdbcTemplate db;
    private final Environment env;

    public Directory(JdbcTemplate db, Environment env) {
        this.db = db;
        this.env = env;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed("employee","EMP-001","林晓","研发部","EMPLOYEE");
        seed("colleague","EMP-006","周远","市场部","EMPLOYEE");
        seed("finance","FIN-001","陈清","财务部","FINANCE");
        seed("manager","MGR-001","方宁","研发部","MANAGER");
        seed("marketing","MGR-006","叶楠","市场部","MANAGER");
        seed("director","DIR-001","周芮","财务部","DIRECTOR");
        seed("admin","ADM-001","系统管理员","信息部","ADMIN");
    }

    private void seed(String login,String id,String name,String department,String role) {
        String password = env.getProperty("claimguard.accounts."+login,"");
        if (!password.isBlank() && find(id) == null)
            insert(id, new Change(login,name,department,role,password,true,0));
    }

    private List<Profile> query(String suffix,Object... args) {
        return db.query("SELECT staff_id,login_name,full_name,department,role_code,active,revision FROM cg_account "+suffix,
                (r,n) -> new Profile(r.getString(1),r.getString(2),r.getString(3),r.getString(4),
                        r.getString(5),r.getBoolean(6),r.getInt(7)), args);
    }
    public List<Profile> list(){return query("ORDER BY staff_id");}
    public Profile find(String id) {
        return query("WHERE staff_id=?",id).stream().findFirst().orElse(null);
    }

    public Profile login(String username, String password) {
        if(password==null || password.getBytes(StandardCharsets.UTF_8).length>72)return null;
        var matches=db.query("SELECT staff_id,pass_hash,revision FROM cg_account WHERE login_name=? AND active=TRUE",
                (rs,i)->new String[]{rs.getString(1),rs.getString(2),rs.getString(3)},username);
        String[] row=matches.isEmpty()?null:matches.get(0);
        if(!encoder.matches(password,row==null?dummy:row[1]) || row==null)return null;
        Profile p=find(row[0]);
        return p!=null && p.active() && p.revision()==Integer.parseInt(row[2])?p:null;
    }

    private void validate(Change c) {
        if(c.username()==null || !c.username().matches("[a-z][a-z0-9._-]{2,47}")
                || c.name()==null || c.name().isBlank() || c.name().length()>64
                || c.department()==null || c.department().isBlank() || c.department().length()>128
                || c.role()==null || !ROLES.contains(c.role()))throw new IllegalArgumentException("账号、角色、部门或姓名不合法");
    }

    private String encode(String password) {
        if(password==null || password.isBlank() || password.length()<8 || password.getBytes(StandardCharsets.UTF_8).length>72)
            throw new IllegalArgumentException("密码至少 8 个字符，最多 72 字节");
        return encoder.encode(password);
    }

    public Profile create(Change change){
        validate(change);
        return insert("USR-"+UUID.randomUUID().toString().substring(0,12),change);
    }

    private Profile insert(String id, Change c) {
        try {
            db.update("INSERT INTO cg_account(staff_id,login_name,full_name,department,role_code,pass_hash,active) VALUES(?,?,?,?,?,?,?)",
                    id,c.username(),c.name().strip(),c.department().strip(),c.role(),encode(c.password()),c.active());
        } catch(DuplicateKeyException ex) { throw new IllegalArgumentException("登录名已被占用"); }
        return find(id);
    }

    @Transactional
    public Profile update(String actor, String id, Change c) {
        validate(c);
        var current=find(id);
        if (current==null || !current.username().equals(c.username())) throw new IllegalArgumentException("账号不存在或登录名已变更");
        if(actor.equalsIgnoreCase(id) && (!c.active() || !"ADMIN".equals(c.role())))
            throw new IllegalArgumentException("不能禁用自己或移除自己的管理员权限");
        String hash=c.password()==null || c.password().isEmpty()?null:encode(c.password());
        if(db.update("""
                UPDATE cg_account SET full_name=?,department=?,role_code=?,active=?,pass_hash=COALESCE(?,pass_hash),
                revision=revision+1 WHERE staff_id=? AND revision=?
                """,c.name().strip(), c.department().strip(), c.role(), c.active(), hash, id, c.revision())!=1)
            throw new IllegalArgumentException("账号已变更，请刷新");
        return find(id);
    }
}
