package fr.alex_app.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class AlexApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(AlexApiApplication.class, args);
    }
}
