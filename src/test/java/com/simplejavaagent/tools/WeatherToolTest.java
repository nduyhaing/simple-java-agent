package com.simplejavaagent.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class WeatherToolTest {

    private static final String PLACES = "https://geocoding-api.open-meteo.com/v1/search?name=";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer service = MockRestServiceServer.bindTo(builder).build();
    private final WeatherTool tool = new WeatherTool(builder.build());

    @Test
    void describesTheCurrentWeather() {
        service.expect(requestTo(PLACES + "Da%20Nang&count=1")).andRespond(withSuccess("""
                {"results": [{"id": 1, "name": "Da Nang", "latitude": 16.07, "longitude": 108.22, "elevation": 7.0,
                  "country_code": "VN", "country": "Vietnam"}], "generationtime_ms": 0.5}
                """, MediaType.APPLICATION_JSON));
        service.expect(requestTo(startsWith("https://api.open-meteo.com/v1/forecast?latitude=16.07&longitude=108.22")))
                .andRespond(withSuccess("""
                        {"latitude": 16.0, "current_units": {"temperature_2m": "°C"}, "current": {"interval": 900,
                          "temperature_2m": 24.5, "relative_humidity_2m": 80, "wind_speed_10m": 9.4, "weather_code": 61}}
                        """, MediaType.APPLICATION_JSON));

        assertThat(tool.weather("Da Nang")).isEqualTo("Da Nang, Vietnam: rain, 24.5 °C, humidity 80%, wind 9.4 km/h");
    }

    @Test
    void saysWhenTheCityIsUnknown() {
        service.expect(requestTo(PLACES + "Nowhere&count=1"))
                .andRespond(withSuccess("{\"generationtime_ms\": 0.5}", MediaType.APPLICATION_JSON));

        assertThat(tool.weather("Nowhere")).isEqualTo("No city found with the name Nowhere");
    }

    @Test
    void triesAgainWhenTheConnectionFails() {
        service.expect(requestTo(startsWith(PLACES))).andRespond(withException(new IOException("timed out")));
        service.expect(requestTo(startsWith(PLACES)))
                .andRespond(withSuccess("{\"generationtime_ms\": 0.5}", MediaType.APPLICATION_JSON));

        assertThat(tool.weather("Nowhere")).isEqualTo("No city found with the name Nowhere");
        service.verify();
    }

    @Test
    void saysWhenTheServiceIsDown() {
        service.expect(requestTo(startsWith(PLACES))).andRespond(withServerError());

        assertThat(tool.weather("Zurich")).contains("not available");
    }
}
