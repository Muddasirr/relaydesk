package io.github.muddasirr.relaydesk.triage;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;

import io.github.muddasirr.relaydesk.DeskProperties;

import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class TriageConfig {

    /** Claude when an API key is configured, otherwise deterministic rules, so the stack runs offline. */
    @Bean
    Triager triager(DeskProperties props) {
        KeywordTriager rules = new KeywordTriager();
        String key = props.triage().anthropicApiKey();
        if (key == null || key.isBlank()) {
            LoggerFactory.getLogger(TriageConfig.class).info("No Anthropic API key: triage uses rules only");
            return rules;
        }
        return new ClaudeTriager(AnthropicOkHttpClient.builder().apiKey(key).build(), props.triage().model(), rules);
    }
}
