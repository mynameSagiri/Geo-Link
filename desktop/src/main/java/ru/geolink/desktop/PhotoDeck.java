package ru.geolink.desktop;

import javafx.beans.property.*;
import java.util.*;
import java.util.concurrent.Callable;

final class PhotoDeck {
    record Position(int index,int count){}
    private List<Callable<byte[]>> frames;
    final ObjectProperty<Position> position=new SimpleObjectProperty<>();
    PhotoDeck(List<Callable<byte[]>> frames,int initial){
        this.frames=List.copyOf(frames);position.set(new Position(Math.clamp(initial,0,Math.max(0,frames.size()-1)),frames.size()));
    }
    static PhotoDeck local(List<byte[]> images,int initial){
        return new PhotoDeck(images.stream().<Callable<byte[]>>map(bytes->()->bytes).toList(),initial);
    }
    static List<Callable<byte[]>> remote(List<FrameRef> refs,Api api){
        return refs.stream().<Callable<byte[]>>map(f->()->api.bytes(f.path(false))).toList();
    }
    void appendSnapshot(List<Callable<byte[]>> current){
        frames=List.copyOf(current);position.set(new Position(index(),frames.size()));
    }
    int index(){return position.get().index();}
    Callable<byte[]> source(){return frames.get(index());}
    void select(int index){
        if(index>=0&&index<frames.size()&&index!=index())position.set(new Position(index,frames.size()));
    }
    void step(int delta){if(frames.size()>1)select(Math.floorMod(index()+delta,frames.size()));}
}
