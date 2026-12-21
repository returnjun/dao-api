package daoha.top.infrastructure.adapter.port;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import daoha.top.domain.channel.model.valobj.ModelCatalogException;
import okhttp3.Headers;

import java.io.IOException;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** 每次发现独立累积。只有确认读完末页，才能取出结果。 */
final class ModelCatalogReader {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private static final String SEGMENT = "[\\p{L}\\p{N}_][\\p{L}\\p{N}_.:+@~-]*";
    private static final Pattern MODEL_ID = Pattern.compile(SEGMENT + "(?:/" + SEGMENT + ")*");
    private static final Pattern NEXT_LINK = Pattern.compile("(?i)\\brel\\s*=\\s*\"?next\\b");
    private final ChannelTypeVO type;
    private final String key;
    private final Set<String> ids = new LinkedHashSet<>();
    private final Set<String> cursors = new HashSet<>();
    private int modelBytes = 2; // JSON 数组的方括号
    private boolean complete;

    ModelCatalogReader(ChannelTypeVO type, String key) {
        this.type = type;
        this.key = key;
    }

    List<String> models() {
        if (!complete) throw incomplete();
        return List.copyOf(ids);
    }

    /** 返回下一页的游标，null 表示已确认完整。 */
    String accept(Headers headers, byte[] bytes) {
        if (complete) throw incomplete();
        String contentType = headers.get("Content-Type");
        if (contentType != null && contentType.regionMatches(true, 0, "text/html", 0, 9)) {
            throw new ModelCatalogException("上游模型目录返回了 HTML 页面");
        }
        JsonNode root;
        try {
            root = JSON.readTree(bytes);
        } catch (IOException invalidJson) {
            throw new ModelCatalogException("上游模型目录不是有效的 JSON");
        }
        boolean nativeNames = type == ChannelTypeVO.GEMINI || type == ChannelTypeVO.OLLAMA;
        JsonNode entries = root.path(nativeNames ? "models" : "data");
        if (root.hasNonNull("error") || (root.has("success") && !root.path("success").asBoolean())
                || !entries.isArray() || entries.isEmpty()) {
            throw new ModelCatalogException("上游模型目录为空或格式不正确");
        }
        rejectUnknownPagination(headers, root, entries.size());
        int previousCount = ids.size();
        for (JsonNode entry : entries) {
            String id = entry.path(nativeNames ? "name" : "id").textValue();
            if (id == null) throw invalidId();
            if (type == ChannelTypeVO.GEMINI) {
                if (!id.startsWith("models/")) throw invalidId();
                id = id.substring("models/".length());
                if (id.contains("/")) throw invalidId();
            }
            if (id.length() > 128 || id.contains("..") || !MODEL_ID.matcher(id).matches()
                    || id.equals(key) || (key != null && key.length() >= 8 && id.contains(key))) {
                throw invalidId();
            }
            if (ids.add(id)) {
                modelBytes += id.getBytes(java.nio.charset.StandardCharsets.UTF_8).length + (ids.size() == 1 ? 2 : 3);
                if (modelBytes > 65535) throw new ModelCatalogException("模型目录超出渠道存储容量");
            }
        }
        if (previousCount == ids.size()) throw incomplete();

        String next = nextCursor(root, entries);
        if (next == null) {
            complete = true;
        } else if (next.isBlank() || next.length() > 4096 || !cursors.add(next) || cursors.size() >= 20) {
            throw incomplete();
        }
        return next;
    }

    private String nextCursor(JsonNode root, JsonNode entries) {
        if (type == ChannelTypeVO.CLAUDE) {
            if (!root.path("has_more").isBoolean()) throw incomplete();
            if (root.path("has_more").booleanValue()) {
                String last = root.path("last_id").textValue();
                if (last == null || !last.equals(entries.get(entries.size() - 1).path("id").textValue())) {
                    throw incomplete();
                }
                return last;
            }
        }
        if (type == ChannelTypeVO.GEMINI && root.hasNonNull("nextPageToken")) {
            String token = root.path("nextPageToken").textValue();
            if (token == null) throw incomplete();
            if (!token.isEmpty()) return token;
        }
        return null;
    }

    private void rejectUnknownPagination(Headers headers, JsonNode root, int size) {
        String total = headers.get("X-Total-Count");
        String pages = headers.get("X-Total-Pages");
        if (headers.get("Content-Range") != null || headers.get("X-Next-Page") != null
                || headers.values("Link").stream().anyMatch(link -> NEXT_LINK.matcher(link).find())
                || (total != null && !String.valueOf(size).equals(total)) || (pages != null && !"1".equals(pages))) {
            throw incomplete();
        }
        for (JsonNode node : List.of(root, root.path("meta"), root.path("links"))) {
            if (!node.isObject()) continue;
            for (String field : List.of("total", "total_count", "totalCount")) {
                if (node.hasNonNull(field) && !String.valueOf(size).equals(node.path(field).asText())) throw incomplete();
            }
            for (String field : List.of("total_pages", "totalPages")) {
                if (node.hasNonNull(field) && !"1".equals(node.path(field).asText())) throw incomplete();
            }
            for (String field : List.of("truncated", "has_more", "hasMore", "has_next", "hasNext", "hasNextPage",
                    "next", "next_page", "nextPage", "next_page_token", "nextPageToken", "next_cursor", "nextCursor", "pagination")) {
                if (node == root && type == ChannelTypeVO.CLAUDE && field.equals("has_more")) continue;
                if (node == root && type == ChannelTypeVO.GEMINI && field.equals("nextPageToken")) continue;
                JsonNode marker = node.get(field);
                if (marker != null && !marker.isNull() && marker.asBoolean(true) && !"".equals(marker.textValue())) {
                    throw incomplete();
                }
            }
        }
    }

    private static ModelCatalogException incomplete() {
        return new ModelCatalogException("上游模型目录不完整或分页方式不受支持");
    }

    private static ModelCatalogException invalidId() {
        return new ModelCatalogException("上游返回了无效的模型 ID");
    }
}
