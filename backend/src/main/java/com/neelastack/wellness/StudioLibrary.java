package com.neelastack.wellness;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import jakarta.servlet.http.HttpServletRequest;
import static org.springframework.http.HttpStatus.*;

@RestController
class StudioLibrary {
    private final JdbcTemplate db;
    private final Path root;
    private final long quota;
    StudioLibrary(JdbcTemplate db,@Value("${UPLOAD_ROOT:/uploads}") String path,
                  @Value("${UPLOAD_QUOTA_MB:5120}") long mb){
        this.db=db;this.root=Path.of(path).toAbsolutePath().normalize();
        this.quota=Math.multiplyExact(mb,1048576L);
    }
    private long used(){return db.queryForObject("SELECT coalesce(sum(bytes),0) FROM studio_asset",Long.class);}
    @GetMapping("/api/admin/library/files")
    Map<String,Object> list(@RequestParam String kind){
        return Map.of("used",used(),"quota",quota,"files",db.queryForList("""
          SELECT file_name,label,bytes,created FROM studio_asset WHERE kind=? ORDER BY created DESC
          """,kind));
    }
    @PostMapping(value="/api/admin/library/{kind}",consumes="application/octet-stream")
    synchronized Map<String,String> upload(@PathVariable String kind,@RequestParam String label,HttpServletRequest request) throws IOException {
        boolean photo=kind.equals("image");
        if((!photo && !kind.equals("lesson")) || label.isBlank() || label.length()>120 || label.chars().anyMatch(Character::isISOControl))
            throw new ResponseStatusException(BAD_REQUEST);
        long max=Math.min((photo?10L:90L)*1048576L,quota-used());
        if(request.getContentLengthLong()>max || max<=0)throw new ResponseStatusException(HttpStatus.valueOf(413));
        Files.createDirectories(root);
        Path temp=Files.createTempFile(root,"pending-",".part");
        try{
            try(var out=Files.newOutputStream(temp)){
                var input=request.getInputStream();
                byte[] buffer=new byte[65536];
                long total=0;
                for(int n;(n=input.read(buffer))!=-1;){
                    if((total+=n)>max)throw new ResponseStatusException(HttpStatus.valueOf(413));
                    out.write(buffer,0,n);
                }
            }
            String extension=photo?image(temp):video(temp);
            String name="studio_"+UUID.randomUUID()+"."+extension;
            Path dest=root.resolve(name);
            long size=Files.size(temp);
            if(size>max)throw new ResponseStatusException(HttpStatus.valueOf(413));
            Files.move(temp,dest,StandardCopyOption.ATOMIC_MOVE);
            try{db.update("INSERT INTO studio_asset(file_name,label,kind,bytes) VALUES (?,?,?,?)",name,label.strip(),kind,size);}
            catch(RuntimeException e){Files.deleteIfExists(dest);throw e;}
            return Map.of("file_name",name);
        }finally{Files.deleteIfExists(temp);}
    }
    // Decode and rewrite JPEG/PNG so only image pixels reach the public endpoint.
    private String image(Path file){
        try{
            java.awt.image.BufferedImage pixels;
            String format;
            try(var input=ImageIO.createImageInputStream(file.toFile())){
                var readers=ImageIO.getImageReaders(input);
                if(!readers.hasNext())throw new ResponseStatusException(UNSUPPORTED_MEDIA_TYPE);
                var reader=readers.next();
                try{
                    reader.setInput(input,true,true);
                    format=reader.getFormatName().toLowerCase(Locale.ROOT);
                    if(!Set.of("jpeg","png").contains(format) || ((long)reader.getWidth(0))*reader.getHeight(0)>12000000)
                        throw new ResponseStatusException(UNSUPPORTED_MEDIA_TYPE);
                    pixels=reader.read(0);
                }finally{reader.dispose();}
            }
            try(var output=Files.newOutputStream(file)){
                if(ImageIO.write(pixels,format,output)) return format;
            }
        }catch(IOException | IllegalArgumentException ignored){}
        throw new ResponseStatusException(UNSUPPORTED_MEDIA_TYPE);
    }
    private String video(Path file) throws IOException {
        try(var in=new RandomAccessFile(file.toFile(),"r")){
            boolean media=false,metadata=false;
            for(int i=0;i<4096;i++){
                long start=in.getFilePointer(),remaining=in.length()-start;
                if(remaining<8)break;
                long size=Integer.toUnsignedLong(in.readInt());
                int type=in.readInt();
                if(i==0 && type!=0x66747970) break; // ftyp
                int header=8;
                if(size==1){size=in.readLong();header=16;}
                if(size==0)size=remaining;
                if(size<header || size>remaining)break;
                if(type==0x6d646174 && size>header)media=true; // mdat
                if(type==0x6d6f6f76 && size>header)metadata=true; // moov
                in.seek(start+size);
                if(in.getFilePointer()==in.length() && media && metadata)return "mp4";
            }
        }catch(EOFException ignored){}
        throw new ResponseStatusException(UNSUPPORTED_MEDIA_TYPE);
    }
    @GetMapping("/api/photos/{name}")
    ResponseEntity<FileSystemResource> photo(@PathVariable String name){
        if(!name.matches("studio_[a-f0-9-]{36}[.](png|jpeg)") ||
           !Files.isRegularFile(root.resolve(name),LinkOption.NOFOLLOW_LINKS) ||
           !Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM studio_asset WHERE file_name=? AND kind='image')",Boolean.class,name)))
            throw new ResponseStatusException(NOT_FOUND);
        return ResponseEntity.ok().contentType(name.endsWith(".png")?MediaType.IMAGE_PNG:MediaType.IMAGE_JPEG)
            .body(new FileSystemResource(root.resolve(name)));
    }
}