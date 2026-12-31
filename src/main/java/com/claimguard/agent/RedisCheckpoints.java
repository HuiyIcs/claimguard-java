package com.claimguard.agent;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.checkpoint.Checkpoint;
import com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver;
import com.alibaba.cloud.ai.graph.serializer.check_point.CheckPointSerializer;
import com.alibaba.cloud.ai.graph.serializer.plain_text.jackson.SpringAIJacksonStateSerializer;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.io.*;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedList;

// Keep framework ordering and checkpoint-id semantics. Redis stores the full bounded history per review.
public final class RedisCheckpoints extends MemorySaver {
    private final StringRedisTemplate redis;
    private final CheckPointSerializer codec=new CheckPointSerializer(new SpringAIJacksonStateSerializer(OverAllState::new));
    public RedisCheckpoints(StringRedisTemplate redis){this.redis=redis;}

    private String key(RunnableConfig config){
        return "cg:checkpoint:v1:"+config.threadId().orElseThrow();
    }

    @Override
    protected LinkedList<Checkpoint> loadedCheckpoints(RunnableConfig config,LinkedList<Checkpoint> cached) throws Exception{
        if(!cached.isEmpty())return cached;
        String value=redis.opsForValue().get(key(config));
        if(value==null)return cached;
        var result=new LinkedList<Checkpoint>();
        try(var in=new ObjectInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(value)))){
            in.setObjectInputFilter(info->info.serialClass()==null ? ObjectInputFilter.Status.UNDECIDED : ObjectInputFilter.Status.REJECTED);
            int count=in.readInt();
            if(count<0 || count>32)throw new IOException("invalid checkpoint count");
            for(int i=0;i<count;i++) result.add(codec.read(in));
        }
        return result;
    }

    @Override
    protected void insertedCheckpoint(RunnableConfig config,LinkedList<Checkpoint> list,Checkpoint checkpoint) throws Exception {
        while(list.size()>32)list.removeLast();
        var bytes=new ByteArrayOutputStream();
        try(var out=new ObjectOutputStream(bytes)){
            out.writeInt(list.size());
            for(var cp:list)codec.write(cp,out);
        }
        redis.opsForValue().set(key(config),Base64.getEncoder().encodeToString(bytes.toByteArray()),Duration.ofDays(7));
    }
    @Override
    protected void updatedCheckpoint(RunnableConfig config,LinkedList<Checkpoint> list,Checkpoint checkpoint)throws Exception{
        insertedCheckpoint(config,list,checkpoint);
    }
    @Override
    protected void releasedCheckpoints(RunnableConfig config,LinkedList<Checkpoint> list,Tag tag){
        redis.delete(key(config));
    }
}
