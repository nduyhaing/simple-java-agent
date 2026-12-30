package com.simplejavaagent.tools;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Current weather from <a href="https://open-meteo.com">Open-Meteo</a>, which needs no key for non-commercial use. */
@Component
class WeatherTool {

    private static final Logger log = LoggerFactory.getLogger(WeatherTool.class);

    record Places(List<Place> results) {
    }

    record Place(String name, String country, double latitude, double longitude) {
    }

    record Forecast(Current current) {
    }

    record Current(
            @JsonProperty("temperature_2m") double temperature,
            @JsonProperty("relative_humidity_2m") int humidity,
            @JsonProperty("wind_speed_10m") double wind,
            @JsonProperty("weather_code") int code) {
    }

    private final RestClient http;

    @Autowired
    WeatherTool(RestClient.Builder builder) {
        this(builder.requestFactory(requestFactory()).build());
    }

    WeatherTool(RestClient http) {
        this.http = http;
    }

    private static JdkClientHttpRequestFactory requestFactory() {
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build());
        factory.setReadTimeout(Duration.ofSeconds(8));
        return factory;
    }

    @Tool(name = "weather", description = "Get the current weather in a city.")
    String weather(@ToolParam(description = "City name only, for example Da Nang") String city) {
        try {
            Places places = get(Places.class,
                    "https://geocoding-api.open-meteo.com/v1/search?name={city}&count=1", city);
            if (places == null || places.results() == null || places.results().isEmpty()) {
                return "No city found with the name " + city;
            }
            Place place = places.results().getFirst();
            Forecast forecast = get(Forecast.class,
                    "https://api.open-meteo.com/v1/forecast?latitude={lat}&longitude={lon}"
                            + "&current=temperature_2m,relative_humidity_2m,wind_speed_10m,weather_code",
                    place.latitude(), place.longitude());
            if (forecast == null || forecast.current() == null) {
                return "The weather service sent no data";
            }
            Current now = forecast.current();
            return "%s, %s: %s, %s °C, humidity %d%%, wind %s km/h".formatted(place.name(), place.country(),
                    describe(now.code()), now.temperature(), now.humidity(), now.wind());
        } catch (RestClientException e) {
            log.warn("The weather service failed", e);
            return "The weather service is not available right now";
        }
    }

    /** Tries twice, because connections from a container sometimes hang. */
    private <T> T get(Class<T> type, String uri, Object... variables) {
        try {
            return http.get().uri(uri, variables).retrieve().body(type);
        } catch (ResourceAccessException e) {
            log.info("The weather service did not respond, trying again: {}", e.getMessage());
            return http.get().uri(uri, variables).retrieve().body(type);
        }
    }

    /** WMO weather codes, grouped. */
    static String describe(int code) {
        return switch (code) {
            case 0 -> "clear sky";
            case 1, 2 -> "partly cloudy";
            case 3 -> "overcast";
            case 45, 48 -> "fog";
            case 51, 53, 55, 56, 57 -> "drizzle";
            case 61, 63, 65, 66, 67, 80, 81, 82 -> "rain";
            case 71, 73, 75, 77, 85, 86 -> "snow";
            case 95, 96, 99 -> "thunderstorm";
            default -> "unknown conditions";
        };
    }
}
