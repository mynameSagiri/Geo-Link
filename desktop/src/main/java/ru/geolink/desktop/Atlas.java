package ru.geolink.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.geometry.Point2D;
import java.io.IOException;
import java.util.*;

final class Atlas {
    record City(String name, String english, double lat, double lon) {
        @Override public String toString() { return name; }
    }
    final List<City> cities;
    final List<List<Point2D>> land = new ArrayList<>();
    final List<List<Point2D>> borders = new ArrayList<>();

    Atlas() {
        ObjectMapper json = new ObjectMapper();
        try (var coast = Atlas.class.getResourceAsStream("/land.json");
             var towns = Atlas.class.getResourceAsStream("/cities.json");
             var lines = Atlas.class.getResourceAsStream("/borders.json")) {
            cities = Arrays.asList(json.readValue(towns, City[].class));
            for (JsonNode feature : json.readTree(coast).path("features")) {
                JsonNode shape = feature.path("geometry");
                JsonNode coordinates = shape.path("coordinates");
                if ("MultiPolygon".equals(shape.path("type").asText())) {
                    coordinates.forEach(this::addPolygon);
                } else addPolygon(coordinates);
            }
            for (JsonNode feature : json.readTree(lines).path("features")) {
                var shape = feature.path("geometry");
                var points = shape.path("coordinates");
                if ("MultiLineString".equals(shape.path("type").asText())) {
                    points.forEach(line -> borders.add(project(line)));
                } else borders.add(project(points));
            }
        } catch (IOException e) { throw new IllegalStateException("Не удалось прочитать карту", e); }
    }
    private void addPolygon(JsonNode rings) {
        land.add(project(rings.get(0)));
    }
    private List<Point2D> project(JsonNode line) {
        List<Point2D> points = new ArrayList<>();
        for (JsonNode p : line) points.add(new Point2D(x(p.get(0).asDouble()), y(p.get(1).asDouble())));
        return points;
    }
    static double x(double lon) { return (lon + 180) / 360; }
    static double y(double lat) {
        double rad = Math.toRadians(Math.clamp(lat, -85.05112878, 85.05112878));
        return (1 - Math.log(Math.tan(rad) + 1 / Math.cos(rad)) / Math.PI) / 2;
    }
    static double lat(double y) { return Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * y)))); }
    static double lon(double x) { return (x - Math.floor(x)) * 360 - 180; }
}
