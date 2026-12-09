package ru.geolink.desktop;

import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

final class AddressSearch {
    record Hit(String name,String context,double lat,double lon,int level,double spanX,double spanY){
        int zoom(double width,double height){
            if(spanX<=0 || spanY<=0 || width<120 || height<120)return level;
            double scale=Math.min((width-60)/(256*spanX),(height-60)/(256*spanY));
            return Math.clamp((int)Math.floor(Math.log(scale)/Math.log(2)),1,18);
        }
    }
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper json=new ObjectMapper();
    private final Map<String,List<Hit>> cache=new LinkedHashMap<>(128,.75f,true);
    List<Hit> find(String query)throws IOException,InterruptedException{
        String key=query.strip().toLowerCase(Locale.ROOT);
        var previous=cache.get(key);if(previous!=null)return previous;
        String country="", term=query;
        for(String iso:Locale.getISOCountries()){
            var locale=new Locale.Builder().setRegion(iso).build();
            String english=locale.getDisplayCountry(Locale.ENGLISH);
            if(english.equalsIgnoreCase(query)||locale.getDisplayCountry(Locale.forLanguageTag("ru")).equalsIgnoreCase(query)){
                country="&layer=country&countrycode="+iso.toLowerCase(Locale.ROOT);term=english;break;
            }
        }
        String base=System.getenv().getOrDefault("GEOLINK_PHOTON_URL","https://photon.komoot.io/api/");
        var uri=URI.create(base+"?limit=6"+country+"&q="+URLEncoder.encode(term,StandardCharsets.UTF_8));
        var req=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(9)).header("User-Agent","GeoLinkDesktop/1.5")
            .header("Accept","application/json").header("Accept-Language","ru,en;q=0.7").build();
        var res=http.send(req,HttpResponse.BodyHandlers.ofByteArray());
        if(res.statusCode()!=200)throw new IOException("Адресный поиск временно недоступен");
        var features=json.readTree(res.body()).path("features");if(!features.isArray())throw new IOException("Неверный ответ поиска");
        var hits=new LinkedHashMap<String,Hit>();
        for(var feature:features){
            var p=feature.path("properties");var pos=feature.path("geometry").path("coordinates");
            double lat=pos.path(1).asDouble(Double.NaN),lon=pos.path(0).asDouble(Double.NaN);
            if(!Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180)continue;
            String name=p.path("name").asText(""),street=p.path("street").asText(""),number=p.path("housenumber").asText("");
            String address=(street+" "+number).strip();
            if((!number.isEmpty()&&!street.isEmpty())||name.isEmpty())name=address;
            if(!country.isEmpty())name=query;
            if(name.isBlank())continue;
            var parts=new LinkedHashSet<String>();
            for(String field:List.of("district","city","state","country")){
                String v=p.path(field).asText("");if(!v.isBlank()&&!v.equalsIgnoreCase(name))parts.add(v);
            }
            String context=String.join(", ",parts);String type=p.path("type").asText("");
            int zoom=switch(type){case "country"->5;case "state","county"->8;case "city"->12;case "district","locality"->14;case "street"->16;default->18;};
            var extent=p.path("extent");double sx=0,sy=0;
            if(extent.size()==4){
                sx=Math.abs(extent.get(2).asDouble()-extent.get(0).asDouble())/360;
                sy=Math.abs(Atlas.y(extent.get(1).asDouble())-Atlas.y(extent.get(3).asDouble()));
            }
            var hit=new Hit(name,context,lat,lon,zoom,sx,sy);
            String id=name+"|"+context+"|"+Math.round(lat*1000)+"|"+Math.round(lon*1000);
            hits.putIfAbsent(id,hit);
        }
        var result=List.copyOf(hits.values());cache.put(key,result);
        if(cache.size()>96)cache.remove(cache.keySet().iterator().next());return result;
    }
}
