package com.documentflow;

import org.springframework.boot.SpringApplication;

public class TestDocumentFlowApplication {

	public static void main(String[] args) {
		SpringApplication.from(DocumentFlowApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
