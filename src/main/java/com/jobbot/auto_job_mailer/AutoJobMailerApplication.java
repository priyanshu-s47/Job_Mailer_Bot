package com.jobbot.auto_job_mailer;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class AutoJobMailerApplication {

	public static void main(String[] args) {
		SpringApplication.run(AutoJobMailerApplication.class, args);
	}

}
