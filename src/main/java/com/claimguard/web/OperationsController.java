package com.claimguard.web;

import com.claimguard.policy.HybridSearch;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import java.math.BigDecimal;

@RestController
@RequestMapping("/api")
public class OperationsController {
    private final HybridSearch search;
    private final JdbcTemplate db;
    private final org.springframework.core.env.Environment env;
    public OperationsController(HybridSearch search,JdbcTemplate db,org.springframework.core.env.Environment env){
        this.search=search;
        this.db=db;
        this.env=env;
    }

    @GetMapping("/search")
    public HybridSearch.Result search(@RequestParam String q){return search.search(q,5);}

    @GetMapping("/monitor")
    public Map<String,Object> monitor(){
        var rows=db.query("""
                SELECT model_name,duration_ms,prompt_tokens,completion_tokens,succeeded,recorded_at
                FROM cg_inference ORDER BY id DESC LIMIT 100
                """,(r,n)->new Call(r.getString(1),r.getLong(2),(Integer)r.getObject(3),(Integer)r.getObject(4),
                        r.getBoolean(5),r.getTimestamp(6).toLocalDateTime()));
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("calls",rows);
        result.put("redis",env.getProperty("claimguard.redis.enabled",Boolean.class,false));
        result.put("hybrid",env.getProperty("claimguard.hybrid.enabled",Boolean.class,false));
        return result;
    }
    public record Call(String model,long ms,Integer input,Integer output,boolean ok,java.time.LocalDateTime time){}
}
