package io.github.muddasirr.relaydesk.web;

import java.time.Duration;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.muddasirr.relaydesk.ticket.StatsService;

import org.springframework.boot.autoconfigure.cache.RedisCacheManagerBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.serializer.Jackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;

@Configuration
public class CacheConfig {

    /** Typed JSON (not JDK serialization) with a short TTL: readable in redis-cli and safe across deploys. */
    @Bean
    RedisCacheManagerBuilderCustomizer deskCaches(ObjectMapper mapper) {
        return builder -> builder.withCacheConfiguration(StatsService.CACHE,
                RedisCacheConfiguration.defaultCacheConfig()
                        .entryTtl(Duration.ofSeconds(10))
                        .serializeValuesWith(SerializationPair.fromSerializer(
                                new Jackson2JsonRedisSerializer<>(mapper, StatsService.DeskStats.class))));
    }
}
