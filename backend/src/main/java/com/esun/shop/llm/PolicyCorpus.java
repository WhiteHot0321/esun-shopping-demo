package com.esun.shop.llm;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Policy documents shipped in the jar ({@code support/policies/*.md}), split into retrieval chunks (task 090 R1).
 *
 * <p>Format: the first {@code # } line is the document title; every {@code ## } heading starts a chunk that runs to the
 * next {@code ## } heading. Text before the first {@code ## } (the "sample content" notice) is not indexed. A chunk's
 * id is {@code <file name>-<section number>}, e.g. {@code returns-3}, and its content is prefixed with the document
 * title and heading so both BM25 and the embedding see what the section is about.
 *
 * <p>The files are part of the build, so a malformed one fails application startup (and the unit test) instead of
 * being skipped quietly.
 */
@Component
public class PolicyCorpus {
    public static final String SOURCE_TYPE = "policy";
    static final String DEFAULT_LOCATION = "classpath*:support/policies/*.md";
    private static final Pattern FILE_STEM = Pattern.compile("[a-z][a-z0-9]*");
    private static final int MAX_SOURCE_ID_LENGTH = 20; // doc_embedding.source_id VARCHAR(20)

    private final Map<String, PolicyChunk> chunks;
    private final List<PolicyChunk> ordered;

    public PolicyCorpus() {
        this(DEFAULT_LOCATION);
    }

    PolicyCorpus(String locationPattern) {
        Map<String, PolicyChunk> loaded = new LinkedHashMap<>();
        for (Resource resource : resources(locationPattern)) {
            String fileName = resource.getFilename();
            String stem = fileName.substring(0, fileName.length() - ".md".length());
            for (PolicyChunk chunk : parse(stem, read(resource))) {
                if (loaded.putIfAbsent(chunk.sourceId(), chunk) != null) {
                    throw new IllegalStateException("Duplicate policy chunk id: " + chunk.sourceId());
                }
            }
        }
        this.chunks = Map.copyOf(loaded);
        this.ordered = List.copyOf(loaded.values());
    }

    public List<PolicyChunk> chunks() {
        return ordered;
    }

    public PolicyChunk find(String sourceId) {
        return chunks.get(sourceId);
    }

    static List<PolicyChunk> parse(String stem, String markdown) {
        if (!FILE_STEM.matcher(stem).matches()) {
            throw new IllegalStateException("Policy file name must be lower-case letters/digits: " + stem + ".md");
        }
        String title = null;
        String heading = null;
        StringBuilder body = new StringBuilder();
        List<PolicyChunk> result = new ArrayList<>();
        for (String rawLine : markdown.replace("\r\n", "\n").split("\n", -1)) {
            String line = rawLine.stripTrailing();
            if (line.startsWith("## ")) {
                if (title == null) {
                    throw new IllegalStateException(stem + ".md: a '# ' title must come before the first '## ' section");
                }
                addChunk(result, stem, title, heading, body);
                heading = line.substring(3).trim();
                body.setLength(0);
            } else if (line.startsWith("# ") && title == null) {
                title = line.substring(2).trim();
            } else if (heading != null) {
                body.append(line).append('\n');
            }
        }
        addChunk(result, stem, title, heading, body);
        if (result.isEmpty()) {
            throw new IllegalStateException(stem + ".md has no '## ' sections");
        }
        return result;
    }

    private static void addChunk(List<PolicyChunk> result, String stem, String title, String heading, StringBuilder body) {
        if (heading == null) {
            return;
        }
        String text = body.toString().trim();
        if (heading.isEmpty() || text.isEmpty()) {
            throw new IllegalStateException(stem + ".md: section '" + heading + "' has an empty heading or body");
        }
        String sourceId = stem + "-" + (result.size() + 1);
        if (sourceId.length() > MAX_SOURCE_ID_LENGTH) {
            throw new IllegalStateException("Policy chunk id longer than " + MAX_SOURCE_ID_LENGTH + ": " + sourceId);
        }
        result.add(new PolicyChunk(sourceId, title + "／" + heading, title + "｜" + heading + "\n" + text));
    }

    private static List<Resource> resources(String locationPattern) {
        try {
            Resource[] found = new PathMatchingResourcePatternResolver().getResources(locationPattern);
            return Arrays.stream(found)
                    .filter(resource -> resource.getFilename() != null && resource.getFilename().endsWith(".md"))
                    .sorted(Comparator.comparing(Resource::getFilename))
                    .toList();
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot list policy documents at " + locationPattern, ex);
        }
    }

    private static String read(Resource resource) {
        try {
            return new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot read policy document " + resource.getFilename(), ex);
        }
    }

    /** One {@code ## } section: {@code title} is "document／heading" for display, {@code content} is what gets indexed. */
    public record PolicyChunk(String sourceId, String title, String content) {
    }
}
