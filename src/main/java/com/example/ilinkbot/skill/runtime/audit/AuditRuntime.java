package com.example.ilinkbot.skill.runtime.audit;

import com.example.ilinkbot.db.model.skill.SkillExecutionAuditRecord;
import com.example.ilinkbot.db.repository.skill.SkillExecutionAuditRepository;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** 审计运行时：记录成功/失败/澄清路径；写入失败不破坏核心业务；敏感字段脱敏。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuditRuntime {

    private static final Pattern SENSITIVE_KEY = Pattern.compile(
            "(?i)(\"(?:api[_ -]?key|password|passwd|token|cookie|secret|authorization)\"\\s*:\\s*\")[^\"]+(\")");

    private final SkillExecutionAuditRepository repository;

    public void record(SkillExecutionAuditRecord record) {
        try {
            repository.insert(record);
        } catch (RuntimeException exception) {
            log.warn("Skill audit write failed traceId={} exceptionType={}",
                    record.traceId(), exception.getClass().getSimpleName());
        }
    }

    public static String mask(String jsonOrText) {
        if (jsonOrText == null) {
            return "";
        }
        return SENSITIVE_KEY.matcher(jsonOrText).replaceAll("$1***$2");
    }
}
