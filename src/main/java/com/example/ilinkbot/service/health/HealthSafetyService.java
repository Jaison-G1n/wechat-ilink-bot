package com.example.ilinkbot.service.health;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class HealthSafetyService {
    private static final List<String> SYMPTOMS = List.of("胸痛", "严重头晕", "剧烈头晕", "明显受伤", "呼吸困难");
    private static final List<String> SUBJECTS = List.of("我", "本人", "现在", "刚刚");

    public boolean shouldBlockWorkout(String text) {
        if (!StringUtils.hasText(text) || isNegatedOrDiscussion(text)) return false;
        for (String symptom : SYMPTOMS) {
            int symptomAt = text.indexOf(symptom);
            if (symptomAt < 0) continue;
            for (String subject : SUBJECTS) {
                int subjectAt = text.indexOf(subject);
                if (subjectAt >= 0 && Math.abs(subjectAt - symptomAt) <= 12) return true;
            }
        }
        return false;
    }

    private boolean isNegatedOrDiscussion(String text) {
        return text.contains("没有胸痛") || text.contains("没胸痛") || text.contains("并不胸痛")
                || text.contains("朋友胸痛") || text.contains("别人胸痛") || text.contains("家人胸痛")
                || text.contains("如何处理胸痛") || text.contains("什么是胸痛") || text.contains("讨论胸痛");
    }
}
