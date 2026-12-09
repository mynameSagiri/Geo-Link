package ru.geolink.server;

import java.io.*;
import javax.imageio.ImageIO;
import java.util.*;
import org.springframework.http.*;
import static org.springframework.http.HttpStatus.*;
import static ru.geolink.server.Accounts.error;

final class Photos {
    static void validate(byte[] photo) {
        validate(photo,false);
    }
    static void validate(byte[] photo,boolean allowGif) {
        if(photo.length>4*1024*1024) throw error(PAYLOAD_TOO_LARGE,"Размер фотографии должен быть до 4 МБ.");
        try(var stream=ImageIO.createImageInputStream(new ByteArrayInputStream(photo))) {
            var readers=ImageIO.getImageReaders(stream);
            if(!readers.hasNext()) throw new IOException();
            var reader=readers.next();
            try {
                reader.setInput(stream);
                String format=reader.getFormatName().toLowerCase(Locale.ROOT);
                if(allowGif && format.equals("gif")){
                    int width=(photo[6]&255)|((photo[7]&255)<<8), height=(photo[8]&255)|((photo[9]&255)<<8);
                    int count=reader.getNumImages(true);
                    if(width==0||height==0||count<1||count>240||(long)width*height*count>16_000_000)
                        throw error(BAD_REQUEST,"GIF слишком велик. Максимум 240 кадров и 16 Мп в сумме.");
                    for(int i=0;i<count;i++){
                        if(reader.getWidth(i)>width||reader.getHeight(i)>height)throw new IOException();
                        reader.read(i);
                    }
                }else{
                    if(!Set.of("png","jpeg").contains(format)||(long)reader.getWidth(0)*reader.getHeight(0)>16_000_000)throw new IOException();
                    reader.read(0);
                }
            } finally { reader.dispose(); }
        } catch(IOException | IndexOutOfBoundsException | IllegalArgumentException e) { throw error(BAD_REQUEST,allowGif?"Выберите корректный JPEG, PNG или GIF.":"Выберите корректную фотографию JPEG или PNG до 16 Мп."); }
    }

    static byte[] thumbnail(byte[] data) throws IOException {
        // Keep GIF timing, disposal and transparency intact in the map preview.
        if(isGif(data))return data;
        var image=ImageIO.read(new ByteArrayInputStream(data));
        double factor=Math.min(1,160.0/Math.max(image.getWidth(),image.getHeight()));
        var small=new java.awt.image.BufferedImage(Math.max(1,(int)(image.getWidth()*factor)),Math.max(1,(int)(image.getHeight()*factor)),java.awt.image.BufferedImage.TYPE_INT_RGB);
        var graphics=small.createGraphics();
        try {
            graphics.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(image,0,0,small.getWidth(),small.getHeight(),java.awt.Color.WHITE,null);
        } finally {graphics.dispose();}
        var buffer=new ByteArrayOutputStream();ImageIO.write(small,"jpg",buffer);
        return buffer.toByteArray();
    }
    private static boolean isGif(byte[] data){return data.length>=10 && data[0]=='G' && data[1]=='I' && data[2]=='F';}
    static ResponseEntity<byte[]> response(byte[] data){
        MediaType type=isGif(data)?MediaType.IMAGE_GIF:data[0]==(byte)137?MediaType.IMAGE_PNG:MediaType.IMAGE_JPEG;
        return ResponseEntity.ok().contentType(type).body(data);
    }
}
