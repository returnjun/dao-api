package daoha.top.domain.security.service.scanner;

import java.util.List;

public class UnicodeScanner implements ISubScanner {
    private static final List<ScanRule> RULES = List.of(
            ScanRule.builtin("unicode", "unicode_steganography", "隐藏的 Unicode 字符",
                    "发现零宽、双向控制、变体选择符或私用区字符。",
                    "[\u200B-\u200D\uFEFF\u202A-\u202E\u2066-\u2069\uFE00-\uFE0F\uE000-\uF8FF]+", "medium")
    );

    @Override
    public List<ScanRule> rules() {
        return RULES;
    }
}
