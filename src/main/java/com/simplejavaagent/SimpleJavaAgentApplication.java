package com.simplejavaagent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class SimpleJavaAgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(SimpleJavaAgentApplication.class, args);
    }
}
