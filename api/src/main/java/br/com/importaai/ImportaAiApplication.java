package br.com.importaai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
public class ImportaAiApplication {
    public static void main(String[] args) {
        SpringApplication.run(ImportaAiApplication.class, args);
    }
}
