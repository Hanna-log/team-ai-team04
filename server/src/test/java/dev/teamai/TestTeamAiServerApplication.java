package dev.teamai;

import org.springframework.boot.SpringApplication;

public class TestTeamAiServerApplication {

	public static void main(String[] args) {
		SpringApplication.from(TeamAiServerApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
