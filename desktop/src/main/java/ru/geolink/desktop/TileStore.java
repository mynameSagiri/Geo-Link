package ru.geolink.desktop;

import javafx.application.Platform;
import javafx.scene.image.Image;
import javafx.scene.image.WritableImage;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

// Only tiles intersecting the visible viewport are requested. Original PNGs stay in the disk cache.
final class TileStore implements AutoCloseable {
    private record Tile(Image day, Image night) { }
    private final Map<String, Tile> images = new LinkedHashMap<>(100, .75f, true);
    boolean night;

    private Image display(Tile tile) { return tile == null ? null : night ? tile.night() : tile.day(); }
    private final Map<String, Long> retryAfter = new HashMap<>();
    private final Set<String> loading = new HashSet<>();
    private final ExecutorService workers = Executors.newFixedThreadPool(4, Thread.ofPlatform().daemon().factory());
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final Path cache = Path.of(System.getProperty("user.home"), ".geolink", "tiles");
    private Set<String> visible = Set.of();
    private boolean closed;

    void viewport(Set<String> keys) { visible = Set.copyOf(keys); }
    boolean failed() { return visible.stream().anyMatch(retryAfter::containsKey); }

    Image cached(int level,int x,int y){return display(images.get(level+"/"+x+"/"+y));}
    Image get(String key, Runnable redraw) {
        Image image = display(images.get(key));
        if (image != null || closed || loading.size() >= 8 ||
                retryAfter.getOrDefault(key, 0L) > System.currentTimeMillis() || !loading.add(key)) return image;
        workers.execute(() -> {
            Tile result = null;
            try { result = read(key); } catch (Exception ignored) { /* Canvas reports unavailable detail. */ }
            Tile ready = result;
            Platform.runLater(() -> {
                loading.remove(key);
                if (closed) return;
                if (ready == null) retryAfter.put(key, System.currentTimeMillis() + 30000);
                else {
                    retryAfter.remove(key);
                    images.put(key, ready);
                    if (images.size() > 100) images.remove(images.keySet().iterator().next());
                }
                redraw.run();
            });
        });
        return null;
    }
    private Tile read(String key) throws Exception {
        Path file = cache.resolve(key + ".png");
        boolean exists = Files.isRegularFile(file);
        if (!exists || Files.getLastModifiedTime(file).toMillis() < System.currentTimeMillis() - Duration.ofDays(7).toMillis()) {
            try {
                var request = HttpRequest.newBuilder(URI.create("https://tile.openstreetmap.org/" + key + ".png"))
                        .header("User-Agent", "GeoLinkDesktop/1.0 (JavaFX student map application)")
                        .timeout(Duration.ofSeconds(8)).build();
                var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
                if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode());
                byte[] png = response.body();
                if (png.length < 8 || png[0] != (byte)137 || png[1] != 80) throw new IOException("PNG");
                Files.createDirectories(file.getParent());
                Path tmp = Files.createTempFile(file.getParent(), "tile", ".part");
                try {
                    Files.write(tmp, png);
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                } finally { Files.deleteIfExists(tmp); }
            } catch (IOException e) { if (!exists) throw e; }
        }
        try (var input = Files.newInputStream(file)) {
            Image source = new Image(input);
            if (source.isError()) throw new IOException("Повреждена карта");
            var out = new WritableImage(256, 256);
            int[] pixels = new int[256 * 256];
            var format = javafx.scene.image.PixelFormat.getIntArgbInstance();
            source.getPixelReader().getPixels(0, 0, 256, 256, format, pixels, 0, 256);
            int[] dark = new int[pixels.length];
            for (int i = 0; i < pixels.length; i++) {
                int rgb = pixels[i], r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
                // Invert luminance for legible street labels while retaining water and park hues.
                int ink = 255 - (54*r + 183*g + 19*b)/256;
                int red = Math.clamp(30 + ink*81/100 + (r-g)/5, 0, 255);
                int green = Math.clamp(26 + ink*73/100 + (g-r)/4, 0, 255);
                int blue = Math.clamp(34 + ink*77/100 + (b-r)/3, 0, 255);
                dark[i] = 0xff000000 | red<<16 | green<<8 | blue;
                // A light paper tint preserves local contrast in roads, labels and terrain.
                pixels[i]=0xff000000 | ((r*82+250*18)/100)<<16 |
                        ((g*82+244*18)/100)<<8 | (b*82+252*18)/100;
            }
            out.getPixelWriter().setPixels(0, 0, 256, 256, format, pixels, 0, 256);
            var darkTile = new WritableImage(256,256);
            darkTile.getPixelWriter().setPixels(0,0,256,256,format,dark,0,256);
            return new Tile(out, darkTile);
        }
    }
    public void close() { closed = true; workers.shutdownNow(); }
}
