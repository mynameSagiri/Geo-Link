package ru.geolink.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.application.Platform;
import javafx.scene.image.Image;
import java.io.ByteArrayInputStream;
import java.util.concurrent.*;
import java.util.function.Consumer;

final class MapFeed implements AutoCloseable {
    private final ExecutorService listener=Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().factory());
    private final ExecutorService pictures=Executors.newFixedThreadPool(3,Thread.ofPlatform().daemon().factory());
    private volatile Api session;
    private Future<?> poll;
    void start(String token,Consumer<JsonNode> snapshot,Consumer<Boolean> connection) {
        stop();
        Api client=new Api();client.token=token;session=client;
        poll=listener.submit(()->{
            String revision="initial";Boolean online=null;
            while(!Thread.currentThread().isInterrupted()&&session==client){
                try{
                    var update=client.get("/map/"+revision);
                    revision=update.get("revision").asText();
                    if(!Boolean.TRUE.equals(online)){deliver(client,()->connection.accept(true));online=true;}
                    if(update.has("places"))deliver(client,()->snapshot.accept(update));
                } catch(InterruptedException e){Thread.currentThread().interrupt();return;}
                catch(Exception ex){
                    if(!Boolean.FALSE.equals(online)){deliver(client,()->connection.accept(false));online=false;}
                    try{Thread.sleep(2200);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();return;}
                }
            }
        });
    }
    private final java.util.Map<FrameRef,Image> previews=new java.util.LinkedHashMap<>(12,.75f,true);
    void detail(FrameRef id,Consumer<Image> ready){
        Image cached=previews.get(id);if(cached!=null){ready.accept(cached);return;}
        Api client=session;if(client==null)return;
        pictures.execute(()->{
            if(session!=client)return;
            try{
                var image=new Image(new ByteArrayInputStream(client.bytes(id.path(false))),540,400,true,true);
                deliver(client,()->{if(!image.isError()){previews.put(id,image);if(previews.size()>10)previews.remove(previews.keySet().iterator().next());ready.accept(image);}});
            }catch(Exception ignored){/* The existing thumbnail remains available. */}
        });
    }
    void thumbnail(FrameRef id,Consumer<Image> ready){
        Api client=session;if(client==null)return;
        pictures.execute(()->{
            if(session!=client)return;
            try{var image=new Image(new ByteArrayInputStream(client.bytes(id.path(true))),160,120,true,true);deliver(client,()->ready.accept(image.isError()?null:image));}
            catch(Exception ex){deliver(client,()->ready.accept(null));}
        });
    }
    private void deliver(Api client,Runnable task){Platform.runLater(()->{if(session==client)task.run();});}
    void stop(){session=null;previews.clear();if(poll!=null)poll.cancel(true);}
    @Override public void close(){stop();listener.shutdownNow();pictures.shutdownNow();}
}
