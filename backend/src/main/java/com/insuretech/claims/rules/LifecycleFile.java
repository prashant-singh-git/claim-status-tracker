package com.insuretech.claims.rules;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

/** Parsed form of lifecycle.yml. */
public record LifecycleFile(Initial initial, List<StatusDefn> statuses, List<TransitionDefn> transitions) {

    public record Initial(String status, String templateKey) {
    }

    public record StatusDefn(String code, String displayName, String customerMessage, String nextSteps,
                             boolean terminal) {
    }

    public record TransitionDefn(String from, String to, boolean requiresNote, boolean notifyCustomer,
                                 String templateKey) {
    }

    @Configuration
    static class Loader {
        @Bean
        LifecycleFile lifecycleFile() {
            try (InputStream in = new ClassPathResource("lifecycle.yml").getInputStream()) {
                return new ObjectMapper(new YAMLFactory()).readValue(in, LifecycleFile.class);
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read lifecycle.yml", e);
            }
        }
    }
}
