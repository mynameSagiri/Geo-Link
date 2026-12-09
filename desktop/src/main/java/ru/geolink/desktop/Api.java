package ru.geolink.desktop;

import com.fasterxml.jackson.databind.*;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.*;
import java.time.Duration;
import java.io.*;
import java.util.Map;

final class Api {
    private final ObjectMapper json = new ObjectMapper();
    private final String base = System.getenv().getOrDefault("GEOLINK_API","http://127.0.0.1:18763/api").replaceAll("/+$","");
    private final HttpClient http;

    Api(){
        var builder=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4));
        if(isLoopback(URI.create(base)))builder.proxy(HttpClient.Builder.NO_PROXY);
        http=builder.build();
    }

    static boolean isLoopback(URI endpoint){
        String host=endpoint.getHost();
        if(host==null)return false;
        if(host.equalsIgnoreCase("localhost")||host.equalsIgnoreCase("localhost."))return true;
        // Only parse address literals here. Public hostnames keep Windows' normal routing.
        if(!host.startsWith("[")&&!host.matches("[0-9.]+"))return false;
        try{return InetAddress.getByName(host).isLoopbackAddress();}
        catch(UnknownHostException e){return false;}
    }
    String endpoint() { return base; }
    static final class ResponseError extends IOException {
        final int status;
        ResponseError(int status, String message) { super(message); this.status = status; }
    }
    volatile String token="";
    JsonNode get(String path) throws Exception { return parse(send(path,null)); }
    JsonNode post(String path,Object body) throws Exception { return parse(send(path,body)); }
    byte[] photo(long id) throws Exception { return send("/places/"+id+"/photo",null); }
    byte[] thumbnail(long id) throws Exception { return send("/places/"+id+"/thumbnail",null); }
    private JsonNode parse(byte[] data) throws IOException {
        return data.length==0 ? json.createObjectNode() : json.readTree(data);
    }
    byte[] bytes(String path) throws Exception {return send(path,null);}
    JsonNode delete(String path) throws Exception {return parse(send(path,null,"DELETE"));}
    private byte[] send(String path,Object body) throws Exception {return send(path,body,body==null?"GET":"POST");}
    private byte[] send(String path,Object body,String method) throws Exception {
        boolean upload=body instanceof Map<?,?> data && (data.containsKey("photos") || data.containsKey("image"));
        var builder=HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(upload?120:16));
        if(!token.isEmpty()) builder.header("Authorization","Bearer "+token);
        if(body!=null) builder.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
        else if(method.equals("DELETE")) builder.DELETE();
        HttpResponse<byte[]> r;
        try { r=http.send(builder.build(),HttpResponse.BodyHandlers.ofByteArray()); }
        catch(IOException e) { throw new IOException("Нет связи с сервером. Проверьте запуск GeoLink и повторите попытку.",e); }
        if(r.statusCode()/100!=2) {
            String message="Сервер вернул ошибку "+r.statusCode();
            try {
                var error=json.readTree(r.body());
                if(error!=null)message=error.path("message").asText(message);
            } catch(IOException ignored) {}
            throw new ResponseError(r.statusCode(), message);
        }
        return r.body();
    }
}
