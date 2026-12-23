package io.github.tarka1939.mysite.curator;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Switches scheduling on, which nothing else in the application uses. */
@Configuration
@ConditionalOnCuratorEnabled
@EnableScheduling
class CuratorConfig {
}
