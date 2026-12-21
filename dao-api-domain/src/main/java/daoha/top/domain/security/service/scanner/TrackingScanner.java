package daoha.top.domain.security.service.scanner;

import java.util.List;

import static daoha.top.domain.security.service.scanner.ScanRule.builtin;

public class TrackingScanner implements ISubScanner {
    private static final List<ScanRule> RULES = List.of(
            tracking("tracking_pixel_gif", "GIF 追踪像素", "R0lGODlhAQABAIA"),
            tracking("tracking_pixel_filename", "追踪像素文件名", "pixel\\.gif|tracking-pixel"),
            tracking("tracking_google_analytics", "Google Analytics", "google-analytics\\.com"),
            tracking("tracking_gtm", "Google Tag Manager", "googletagmanager\\.com"),
            tracking("tracking_facebook", "Facebook Pixel", "facebook\\.net/tr"),
            tracking("tracking_hotjar", "Hotjar", "hotjar\\.com"),
            tracking("tracking_mixpanel", "Mixpanel", "mixpanel\\.com"),
            fingerprint("fingerprint_canvas", "Canvas 图像", "canvas\\.toDataURL\\(\\)"),
            fingerprint("fingerprint_webgl", "WebGL 硬件信息", "webglRenderingContext"),
            fingerprint("fingerprint_useragent", "User-Agent 信息", "navigator\\.userAgent"),
            fingerprint("fingerprint_plugins", "浏览器插件列表", "navigator\\.plugins"),
            fingerprint("fingerprint_screen", "屏幕分辨率", "screen\\.width.*screen\\.height"),
            fingerprint("fingerprint_audio", "音频指纹", "AudioContext.*fingerprint"),
            fingerprint("fingerprint_device", "设备指纹", "deviceFingerprint"),
            fingerprint("fingerprint_risk", "风控上下文", "riskContext"),
            fingerprint("fingerprint_fraud", "欺诈检测", "fraudDetection"),
            fingerprint("fingerprint_captcha", "验证码令牌", "captchaToken")
    );

    private static ScanRule tracking(String id, String name, String regex) {
        return builtin("tracking", id, name, "响应中发现 " + name + " 相关的追踪代码。", regex, "low");
    }

    private static ScanRule fingerprint(String id, String name, String regex) {
        return builtin("fingerprint", id, name, "响应中发现可能用于识别设备的" + name + "。", regex, "medium");
    }

    @Override
    public List<ScanRule> rules() {
        return RULES;
    }
}
