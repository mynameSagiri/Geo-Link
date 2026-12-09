package ru.geolink.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

record FrameRef(long place,long id) {
    String path(boolean thumb) {
        String base="/places/"+place;
        if(id==0)return base+(thumb?"/thumbnail":"/photo");
        return base+"/gallery/"+id+(thumb?"/thumb":"/image");
    }
    static List<FrameRef> list(JsonNode place){
        if(!place.path("photo").asBoolean())return List.of();
        long id=place.path("id").asLong();
        List<FrameRef> frames=new ArrayList<>();frames.add(new FrameRef(id,0));
        String extra=place.path("extra_frames").asText("");
        if(!extra.isBlank())for(String key:extra.split(","))frames.add(new FrameRef(id,Long.parseLong(key)));
        return List.copyOf(frames);
    }
}
