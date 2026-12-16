package com.cardarena.server.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration
public class SchedulingConfig {

  /**
   * Runs every game timer: turn clocks, run-out steps, showdown pauses, bot moves and disconnect
   * grace periods. Timer tasks are short and guarded by a per-room lock, so a small pool
   * serves many rooms.
   */
  @Bean
  ThreadPoolTaskScheduler gameTaskScheduler() {
    ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    scheduler.setPoolSize(Math.max(4, Runtime.getRuntime().availableProcessors()));
    scheduler.setThreadNamePrefix("game-timer-");
    scheduler.setRemoveOnCancelPolicy(true);
    scheduler.setWaitForTasksToCompleteOnShutdown(false);
    return scheduler;
  }

  /** Sends STOMP heartbeats; kept apart from game timers so neither can starve the other. */
  @Bean
  ThreadPoolTaskScheduler stompHeartbeatScheduler() {
    ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    scheduler.setPoolSize(1);
    scheduler.setThreadNamePrefix("stomp-heartbeat-");
    return scheduler;
  }
}
