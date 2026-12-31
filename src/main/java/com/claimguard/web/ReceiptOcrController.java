package com.claimguard.web;

import com.claimguard.service.Receipts;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@RestController
public class ReceiptOcrController {
    private final Receipts receipts;
    private final Semaphore slots=new Semaphore(2);

    public ReceiptOcrController(Receipts receipts) {this.receipts=receipts;}

    @PostMapping("/api/ocr")
    public Map<String,String> recognize(@RequestBody Receipts.Upload file) {
        if(!slots.tryAcquire())throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        Process process=null;
        try{
            receipts.checkImage(file.content());
            var executable=Path.of("target","ReceiptOcr.exe").toAbsolutePath();
            process=new ProcessBuilder(executable.toString()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            var stdout=process.getInputStream();
            var result=CompletableFuture.supplyAsync(()->{
                try(stdout){return new String(stdout.readNBytes(65536),StandardCharsets.UTF_8);}
                catch(IOException e){throw new IllegalStateException(e);}
            });
            try(var stdin=process.getOutputStream()){stdin.write(file.content());}
            if(!process.waitFor(15,TimeUnit.SECONDS) || process.exitValue()!=0)
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
            return Map.of("text",result.get(2,TimeUnit.SECONDS).strip());
        }catch(IllegalArgumentException | ResponseStatusException e){throw e;}
        catch(Exception e){
            if(e instanceof InterruptedException)Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }finally{
            if(process!=null && process.isAlive())process.destroyForcibly();
            slots.release();
        }
    }
}
