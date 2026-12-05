package com.insuretech.claims.notify;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** Renders {@code templates/<key>.<channel>.txt}, replacing {{variable}} placeholders. */
@Component
public class MessageTemplates {

    public String render(String templateKey, Channel channel, Map<String, String> vars) {
        String path = "templates/" + templateKey + "." + channel.name().toLowerCase(Locale.ROOT) + ".txt";
        String text;
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Missing message template " + path, e);
        }
        for (Map.Entry<String, String> v : vars.entrySet()) {
            text = text.replace("{{" + v.getKey() + "}}", v.getValue() == null ? "" : v.getValue());
        }
        return text.strip();
    }
}
