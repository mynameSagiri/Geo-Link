package ru.geolink.desktop;

import javafx.scene.image.Image;
import javafx.stage.*;
import java.io.*;
import java.nio.file.Files;

final class PhotoFiles {
    static byte[] choose(Stage owner) throws IOException {
        var chooser=chooser();File file=chooser.showOpenDialog(owner);return file==null?null:read(file);
    }
    private static FileChooser chooser(){
        var chooser=new FileChooser();chooser.setTitle("Выберите фотографии");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JPEG или PNG","*.jpg","*.jpeg","*.png","*.JPG","*.JPEG","*.PNG"));
        return chooser;
    }
    static java.util.List<File> selectMany(Stage owner){
        var chooser=chooser();
        chooser.getExtensionFilters().setAll(new FileChooser.ExtensionFilter("JPEG, PNG или GIF","*.jpg","*.jpeg","*.png","*.gif","*.JPG","*.JPEG","*.PNG","*.GIF"));
        var files=chooser.showOpenMultipleDialog(owner);return files==null?java.util.List.of():java.util.List.copyOf(files);
    }
    static java.util.List<byte[]> readMany(java.util.List<File> files) throws IOException{
        if(files.size()>8)throw new IOException("За один раз можно добавить до 8 фотографий.");
        var images=new java.util.ArrayList<byte[]>();
        for(var file:files)images.add(read(file));return images;
    }
    private static byte[] read(File file)throws IOException{
        if(Files.size(file.toPath())>4L*1024*1024)throw new IOException("Выберите файл до 4 МБ.");
        byte[] bytes=Files.readAllBytes(file.toPath());
        if(bytes.length>=10 && bytes[0]=='G' && bytes[1]=='I' && bytes[2]=='F'){
            try(var stream=javax.imageio.ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))){
                var reader=javax.imageio.ImageIO.getImageReadersByFormatName("gif").next();
                try{
                    reader.setInput(stream);
                    int w=(bytes[6]&255)|((bytes[7]&255)<<8),h=(bytes[8]&255)|((bytes[9]&255)<<8),frames=reader.getNumImages(true);
                    if(w==0||h==0||frames<1||frames>240||(long)w*h*frames>16_000_000)
                        throw new IOException("GIF слишком велик. Максимум 240 кадров и 16 Мп в сумме.");
                    for(int i=0;i<frames;i++)if(reader.getWidth(i)>w||reader.getHeight(i)>h)throw new IOException("Некорректный размер кадра GIF.");
                }finally{reader.dispose();}
            }
        }
        if(new Image(new ByteArrayInputStream(bytes),150,100,true,true).isError())throw new IOException("Не удалось открыть фотографию.");
        return bytes;
    }
}
