package com.claimguard.web;

import com.claimguard.policy.PolicyStore;
import com.claimguard.security.Directory;
import com.claimguard.security.Directory.Profile;
import com.claimguard.security.Tokens;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class AccountController {
    public record Login(String username, String password) {}
    public record Clause(String id, String title, String text) {}
    private final Tokens tokens;
    private final PolicyStore store;
    private final Directory directory;

    public AccountController(Directory directory, Tokens tokens, PolicyStore store) {
        this.directory=directory;
        this.tokens=tokens;
        this.store=store;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Login login) {
        Profile user=directory.login(login.username(),login.password());
        if(user==null)return ResponseEntity.status(401).body(new ApiError("unauthorized", "账号或密码错误"));
        return ResponseEntity.ok(Map.of("token", tokens.issue(user), "profile", user));
    }

    @GetMapping("/me")
    public Profile current(Principal principal) { return directory.find(principal.getName()); }

    @GetMapping("/admin/accounts")
    public List<Profile> list(){ return directory.list(); }

    @PostMapping("/admin/accounts")
    public Profile create(@RequestBody Directory.Change change){return directory.create(change);}

    @PostMapping("/admin/accounts/{id}")
    public Profile update(@PathVariable String id, Principal principal, @RequestBody Directory.Change change){
        return directory.update(principal.getName(),id,change);
    }

    @GetMapping("/policies")
    public List<Clause> clauses() {
        return store.policies().stream().map(p -> new Clause(p.id(), p.title(), p.text())).toList();
    }
}
