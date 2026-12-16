package com.cardarena.server;

import com.cardarena.server.support.TestcontainersConfig;
import org.springframework.boot.SpringApplication;

/**
 * Runs the application against throwaway PostgreSQL and Redis containers:
 * {@code ./gradlew :server:bootTestRun}. Nothing to install or start by hand.
 */
public class TestCardArenaApplication {

  public static void main(String[] args) {
    SpringApplication.from(CardArenaApplication::main)
        .with(TestcontainersConfig.class)
        .run(args);
  }
}
