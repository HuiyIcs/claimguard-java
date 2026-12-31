package com.claimguard.agent;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import org.springframework.ai.chat.observation.ChatModelObservationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import com.claimguard.support.JsonSupport;

@Component
public class InferenceMetrics implements ObservationHandler<ChatModelObservationContext> {
    private final JdbcTemplate db;
    public InferenceMetrics(JdbcTemplate db){this.db=db;}
    public boolean supportsContext(Observation.Context ctx){return ctx instanceof ChatModelObservationContext;}
    public void onStart(ChatModelObservationContext ctx){ctx.put(InferenceMetrics.class,System.nanoTime());}
    public void onStop(ChatModelObservationContext ctx){
        Long start=ctx.get(InferenceMetrics.class);
        if(start==null)return;
        try {
            long ms=(System.nanoTime()-start)/1_000_000;
            var response=ctx.getResponse();
            var metadata=response==null?null:response.getMetadata();
            var usage=metadata==null?null:metadata.getUsage();
            boolean known=usage!=null && usage.getTotalTokens()!=null && usage.getTotalTokens()>0;
            String model=metadata==null?null:metadata.getModel();
            db.update("""
                    INSERT INTO cg_inference(model_name,duration_ms,prompt_tokens,completion_tokens,succeeded,recorded_at)
                    VALUES(?,?,?,?,?,?)
                    """,model==null || model.isBlank()?"unknown":model,ms,known?usage.getPromptTokens():null,
                    known?usage.getCompletionTokens():null,ctx.getError()==null && response!=null,JsonSupport.nowUtcMicros());
        } catch(RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("Unable to record chat metrics",e);
        }
    }
}
