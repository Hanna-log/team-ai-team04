package dev.teamai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class TeamAiServerApplication {

	public static void main(String[] args) {
		SpringApplication.run(TeamAiServerApplication.class, args);
	}

}
