package daoha.top.domain.gateway.model.valobj;

import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import daoha.top.domain.channel.service.dispatcher.ModelRoutingPolicy;

import java.util.Locale;
import java.util.regex.Pattern;

import static daoha.top.domain.gateway.model.valobj.ModelTestTypeVO.*;

/**
 * 根据上游 ID 和渠道协议选择最可能有效的测试。仅给出建议，成功与否以真实调用为准。
 * autoTest 表示可参加用户主动发起的批量测试，不会在读取目录或定时同步时执行推理。
 */
public record ModelCapability(String category, String protocol, String testType, boolean autoTest, String note) {
    private static final Pattern REALTIME = tokens("realtime|live");
    private static final Pattern AUDIO = tokens("audio|tts|stt|whisper|transcribe|transcription|asr|speech|voice");
    private static final Pattern IMAGE_MODEL = tokens("image|imagen|dall-e|flux|cogview|seedream|stable-diffusion");
    private static final Pattern OTHER_MEDIA = tokens("video|sora|veo|seedance|music|lyria");
    private static final Pattern SAFETY = tokens("moderation|moderations|omni-moderation");
    private static final Pattern RANK = tokens("rerank|reranker|reranking");
    private static final Pattern VECTOR = tokens("embed|embedding|embeddings|bge|e5|mxbai-embed|gte");
    private static final Pattern SEARCH = tokens("search|deep-research");
    private static final Pattern OPENAI_TEXT = Pattern.compile(
            "(?:gpt-(?:[3-9](?:[.][0-9]+)?o?|oss)|o[134]|chat-latest|chatgpt-4o|codex)(?:[-.:].*)?");
    private static final Pattern RESPONSES_MODEL = Pattern.compile("(?:gpt-[5-9]|o[134]|codex|chat-latest)(?:[-.:].*)?");
    private static final Pattern OTHER_TEXT = Pattern.compile(
            "(?:deepseek|claude|gemini|gemma|qwen|glm|kimi|moonshot|doubao|llama|mistral|mixtral|yi|baichuan|ernie|grok|command-r|phi|minimax)"
                    + "(?:[0-9]|[-.:_]|$).*");
    private static final Pattern OFFICIAL = Pattern.compile("(?i)https://api[.]openai[.]com(?::443)?(?:/v1)?/?");
    private static final ModelCapability UNKNOWN = new ModelCapability(
            "unknown", "待确认", null, false, "无法确定上游协议，请手动选择测试方式");

    public static ModelCapability infer(ChannelTypeVO type, String baseUrl, String model) {
        if (type == null || !ModelRoutingPolicy.validModel(model)) return UNKNOWN;
        // 兼容中转商的厂商前缀、Hugging Face 仓库名及 Ollama 的版本标签。
        String id = model.substring(model.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        if (REALTIME.matcher(id).find()) return unsupported("realtime", "Realtime");
        if (AUDIO.matcher(id).find()) return unsupported("audio", "Audio");
        if (OTHER_MEDIA.matcher(id).find()) return unsupported("unknown", "多媒体");
        if (IMAGE_MODEL.matcher(id).find()) {
            if (type == ChannelTypeVO.GEMINI || type == ChannelTypeVO.CLAUDE) return unsupported("image", "图片生成");
            return new ModelCapability("image", "Images", IMAGE.getValue(), false, "生成图片可能产生较高费用，仅支持单独测试");
        }
        if (SAFETY.matcher(id).find()) {
            if (nativeOnly(type)) return unsupported("moderation", "Moderations");
            return suggest("moderation", "Moderations", MODERATION);
        }
        // BGE 同时有向量和重排模型，先匹配更明确的 reranker。
        if (RANK.matcher(id).find()) {
            if (nativeOnly(type)) return unsupported("rerank", "Rerank");
            return suggest("rerank", "Rerank", RERANK);
        }
        if (VECTOR.matcher(id).find()) {
            if (type == ChannelTypeVO.CLAUDE) return unsupported("embedding", "Embeddings");
            return suggest("embedding", type == ChannelTypeVO.GEMINI ? "embedContent" : "Embeddings", EMBEDDINGS);
        }
        if (!OPENAI_TEXT.matcher(id).matches() && !OTHER_TEXT.matcher(id).matches()) return UNKNOWN;
        if (type == ChannelTypeVO.CLAUDE) return suggest("text", "Messages", CHAT);
        if (type == ChannelTypeVO.GEMINI) return suggest("text", "generateContent", CHAT);
        if (SEARCH.matcher(id).find()) {
            boolean research = id.contains("deep-research");
            return new ModelCapability("text", research ? "Responses" : "Chat Completions",
                    (research ? RESPONSES : CHAT).getValue(), false, "联网搜索可能产生额外费用，仅支持单独测试");
        }
        if (type == ChannelTypeVO.OPENAI && baseUrl != null && OFFICIAL.matcher(baseUrl).matches()
                && RESPONSES_MODEL.matcher(id).matches()) {
            return suggest("text", "Responses", RESPONSES);
        }
        return suggest("text", "Chat Completions", CHAT);
    }

    private static boolean nativeOnly(ChannelTypeVO type) {
        return type == ChannelTypeVO.CLAUDE || type == ChannelTypeVO.GEMINI;
    }

    private static ModelCapability suggest(String category, String protocol, ModelTestTypeVO test) {
        return new ModelCapability(category, protocol, test.getValue(), true, "按模型名称和渠道推断，需实际调用确认");
    }

    private static ModelCapability unsupported(String category, String protocol) {
        return new ModelCapability(category, protocol, null, false, "当前渠道适配器暂不支持此类测试");
    }

    private static Pattern tokens(String alternatives) {
        return Pattern.compile("(?:^|[-._:])(?:" + alternatives + ")(?=$|[-._:])");
    }
}
