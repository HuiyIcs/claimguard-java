package com.claimguard.policy;

import com.claimguard.domain.PolicyHit;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

@Service
public class HybridSearch {
    public record Result(String mode,List<PolicyHit> hits) {}
    private record Ranked(int index,double score){}
    private final PolicyRetriever bm25;
    private final PolicyStore store;
    private final boolean enabled;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final ObjectMapper mapper=new ObjectMapper();
    private volatile double[][] vectors;
    private static final String MODEL="qwen3-embedding:0.6b";

    public HybridSearch(PolicyRetriever bm25,PolicyStore store,@Value("${claimguard.hybrid.enabled:false}") boolean enabled){
        this.bm25=bm25;
        this.store=store;
        this.enabled=enabled;
    }
    private double[][] embed(List<String> texts) throws Exception{
        String body=mapper.writeValueAsString(Map.of("model",MODEL,"input",texts,"keep_alive","10m"));
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:11434/api/embed"))
                .timeout(Duration.ofSeconds(50)).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        var response=client.send(request,HttpResponse.BodyHandlers.ofString());
        if(response.statusCode()!=200)throw new IllegalStateException("embedding not available");
        double[][] result=mapper.treeToValue(mapper.readTree(response.body()).required("embeddings"),double[][].class);
        if(result.length!=texts.size())throw new IllegalStateException("missing vectors");
        return result;
    }
    private synchronized double[][] index() throws Exception {
        if(vectors==null)vectors=embed(store.policies().stream().map(p->p.title()+" "+p.text()).toList());
        return vectors;
    }
    private static double cosine(double[] a,double[] b){
        if(a.length!=b.length)throw new IllegalArgumentException();
        double dot=0,x=0,y=0;
        for(int i=0;i<a.length;i++){dot+=a[i]*b[i];x+=a[i]*a[i];y+=b[i]*b[i];}
        double score=dot/Math.sqrt(x*y);
        if(!Double.isFinite(score))throw new IllegalArgumentException();
        return score;
    }

    public List<PolicyHit> ranked(String query) {
        return search(query, store.size()).hits();
    }

    public Result search(String query,int topK){
        if(query==null || query.isBlank() || query.length()>512)throw new IllegalArgumentException("请输入 1–512 字的检索内容");
        var lexical=bm25.search(query,store.size());
        if(enabled)try{
            var document=index();
            double[] q=embed(List.of(query))[0];
            var dense=new ArrayList<Ranked>();
            for(int i=0;i<document.length;i++)dense.add(new Ranked(i,cosine(document[i],q)));
            dense.sort(Comparator.comparingDouble(Ranked::score).reversed());
            var scores=new HashMap<String,Double>();
            for(int i=0;i<dense.size();i++) {
                double weight=1.0/(60+i+1);
                scores.merge(store.policies().get(dense.get(i).index()).id(),weight,Double::sum);
                if(i<lexical.size())scores.merge(lexical.get(i).policyId(),weight,Double::sum);
            }
            var hits=store.policies().stream().map(p->new PolicyHit(p.id(),p.title(),p.category(),p.text(),
                    scores.get(p.id()),"policies.yaml#"+p.id()))
                    .sorted(Comparator.comparingDouble(PolicyHit::score).reversed().thenComparing(PolicyHit::policyId))
                    .limit(topK).toList();
            return new Result("hybrid",hits);
        }catch(Exception e){
            if(e instanceof InterruptedException)Thread.currentThread().interrupt();
        }
        return new Result(enabled?"bm25_fallback":"bm25",lexical.stream().limit(topK).toList());
    }
}
