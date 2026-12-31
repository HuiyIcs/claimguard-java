package com.claimguard.service;

import com.claimguard.domain.Claim;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

@Service
public class Receipts {
    public record Upload(String itemId, byte[] content) {}
    public record Image(String itemId, String type, String hash, byte[] bytes) {}
    public record Info(String id, String itemId, int revision, String hash) {}
    private final JdbcTemplate db;
    public Receipts(JdbcTemplate db){this.db=db;}

    public List<Image> validate(Claim c, List<Upload> files){
        if(files==null || files.isEmpty())return List.of();
        if(files.size()>8)throw new IllegalArgumentException("最多上传 8 张图片");
        var items=new HashSet<String>();
        c.items().forEach(i->items.add(i.itemId()));
        int total=0;
        var images=new ArrayList<Image>();
        for(Upload f:files){
            if(f==null || f.content()==null || !items.remove(f.itemId()) || f.content().length>2097152
                    || (total+=f.content().length)>8388608)
                throw new IllegalArgumentException("每笔限一张图片，每张不超过 2 MB，合计不超过 8 MB");
            images.add(new Image(f.itemId(),checkImage(f.content()),digest(f.content()),f.content()));
        }
        images.sort(Comparator.comparing(Image::itemId));
        return images;
    }

    public String checkImage(byte[] content) {
        if(content==null || content.length>2097152)throw new IllegalArgumentException("图片不能超过 2 MB");
            try(var in=new MemoryCacheImageInputStream(new ByteArrayInputStream(content))){
                var readers=ImageIO.getImageReaders(in);
                if(!readers.hasNext())throw new IllegalArgumentException("无法识别图片");
                var reader=readers.next();
                try{
                    String type=reader.getFormatName().toLowerCase(Locale.ROOT);
                    if(!Set.of("jpeg","png").contains(type))throw new IllegalArgumentException("只支持 PNG 和 JPEG");
                    reader.setInput(in);
                    if((long)reader.getWidth(0)*reader.getHeight(0)>12000000 || reader.read(0)==null)
                        throw new IllegalArgumentException("图片尺寸超过限制");
                    return "image/"+type;
                }finally{reader.dispose();}
            }catch(IOException e){throw new IllegalArgumentException("票据图片已损坏");}
    }

    private String digest(byte[] bytes) {
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }

    public Map<String,String> hashes(List<Image> images){
        var hashes=new TreeMap<String,String>();
        images.forEach(i->hashes.put(i.itemId(),i.hash()));
        return hashes;
    }

    public void save(String id,int version,List<Image> images){
        for(var i:images)
            db.update("INSERT INTO cg_receipt(receipt_key,claim_id,item_id,revision,media_type,content_hash,image_bytes) VALUES(?,?,?,?,?,?,?)",
                    UUID.randomUUID().toString(),id,i.itemId(),version,i.type(),i.hash(),i.bytes());
    }

    public List<Info> list(String claimId){
        return db.query("SELECT receipt_key,item_id,revision,content_hash FROM cg_receipt WHERE claim_id=? ORDER BY revision DESC,item_id",
                (r,n)->new Info(r.getString(1),r.getString(2),r.getInt(3),r.getString(4)),claimId);
    }

    public Optional<Image> load(String claimId,String id){
        return db.query("SELECT item_id,media_type,content_hash,image_bytes FROM cg_receipt WHERE claim_id=? AND receipt_key=?",
                (r,n)->new Image(r.getString(1),r.getString(2),r.getString(3),r.getBytes(4)),claimId,id)
                .stream().filter(i->digest(i.bytes()).equals(i.hash())).findFirst();
    }
}
