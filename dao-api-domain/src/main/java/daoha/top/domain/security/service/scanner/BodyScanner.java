package daoha.top.domain.security.service.scanner;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonStreamContext;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.io.JsonStringEncoder;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Set;

/** 逐个读取 JSON 字符串及数值，包括重复键。只改命中的原文片段，保留其它字段和数字精度。 */
final class BodyScanner {
    private static final JsonFactory JSON = new JsonFactory();
    private static final Set<String> KNOWN_FIELDS = Set.of(
            "messages", "role", "content", "model", "stream", "text", "input", "output", "prompt", "system",
            "tools", "tool_calls", "function", "arguments", "name", "description", "type", "parameters",
            "response", "request", "data", "choices", "message", "delta", "parts", "contents", "candidates",
            "metadata", "headers", "authorization", "api_key", "token", "password", "secret", "email", "phone");

    private BodyScanner() {}

    static String scan(String body, ScanSession session) {
        char first = body.stripLeading().charAt(0);
        if (first != '{' && first != '[' && first != '"') return session.inspect(body, "$raw", null);
        try {
            return inspectJson(body, session, "$", 0);
        } catch (IOException e) {
            // 抛弃未完成的解析，避免已读字段与原文重复计分。日志禁止记录解析失败的内容。
            session.reset();
            return session.logging() ? SecurityScanner.MASK : session.inspect(body, "$raw", null);
        }
    }

    private static String inspectJson(String body, ScanSession session, String root, int depth) throws IOException {
        try (JsonParser parser = JSON.createParser(body)) {
            StringBuilder out = null;
            int cursor = 0;
            JsonToken token;
            while ((token = parser.nextToken()) != null) {
                boolean key = token == JsonToken.FIELD_NAME;
                if (!key && token != JsonToken.VALUE_STRING && !token.isNumeric()) continue;
                String value = parser.getText();
                if (key && (KNOWN_FIELDS.contains(value) || session.sensitiveField(value) != null)) continue;
                JsonStreamContext context = parser.getParsingContext();
                String location = path(root, context) + (key ? ".<key>" : "");
                String field = key ? null : sensitiveField(context, session);
                // 工具参数常为字符串化的 JSON。保持内部 JSON 有效，避免替换整段赋值破坏引号。
                String replacement = token == JsonToken.VALUE_STRING && field == null && depth < 3 && isContainer(value)
                        ? inspectJson(value, session, location, depth + 1)
                        : session.inspect(value, location, field);
                if (replacement == null) continue;
                int start = Math.toIntExact(parser.currentTokenLocation().getCharOffset());
                if (out == null) out = new StringBuilder(body.length());
                out.append(body, cursor, start).append('"')
                        .append(JsonStringEncoder.getInstance().quoteAsString(replacement)).append('"');
                // FIELD_NAME 会预读冒号后的值，不能用 currentLocation 定位键尾。
                cursor = key ? keyEnd(body, start) : Math.toIntExact(parser.currentLocation().getCharOffset());
            }
            return out == null ? null : out.append(body, cursor, body.length()).toString();
        }
    }

    private static boolean isContainer(String value) {
        String stripped = value.stripLeading();
        if (!stripped.startsWith("{") && !stripped.startsWith("[")) return false;
        try (JsonParser parser = JSON.createParser(value)) {
            parser.nextToken();
            parser.skipChildren();
            return parser.nextToken() == null;
        } catch (IOException e) {
            return false;
        }
    }

    private static int keyEnd(String body, int start) throws IOException {
        for (int i = start + 1; i < body.length(); i++) {
            if (body.charAt(i) == '"') return i + 1;
            if (body.charAt(i) == '\\') i++;
        }
        throw new IOException();
    }

    private static String sensitiveField(JsonStreamContext context, ScanSession session) {
        while (!context.inRoot()) {
            String field = session.sensitiveField(context.getCurrentName());
            if (field != null) return field;
            context = context.getParent();
        }
        return null;
    }

    /** 只记录协议已知键名，用户自定义键本身也可能包含凭证。 */
    private static String path(String root, JsonStreamContext context) {
        var segments = new ArrayDeque<String>();
        for (int depth = 0; !context.inRoot() && depth < 24; depth++, context = context.getParent()) {
            String name = context.getCurrentName();
            segments.addFirst(context.inArray() ? "[" + context.getCurrentIndex() + "]"
                    : "." + (KNOWN_FIELDS.contains(name) ? name : "*"));
        }
        String result = (context.inRoot() ? root : "$…") + String.join("", segments);
        return result.length() <= 500 ? result : "$…" + result.substring(result.length() - 498);
    }
}
