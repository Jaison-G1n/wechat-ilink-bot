package com.example.ilinkbot.skill.runtime;

import com.example.ilinkbot.skill.api.BusinessSkill;
import com.example.ilinkbot.skill.api.RiskLevel;
import com.example.ilinkbot.skill.api.SkillMetadata;
import com.example.ilinkbot.skill.api.SkillParameterCodec;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 仅注册三个首批 Skill；重复 code 启动失败；风险等级以 SkillMetadata 为准。 */
@Component
public class SkillRegistry {

    private final Map<String, SkillEntry> entries = new LinkedHashMap<>();

    public SkillRegistry(List<BusinessSkill<?, ?>> skills) {
        for (BusinessSkill<?, ?> skill : skills) {
            SkillMetadata metadata = skill.metadata();
            if (metadata == null || !metadata.code().equals(skill.code())) {
                throw new IllegalStateException("Skill metadata/code mismatch for " + skill.getClass().getSimpleName());
            }
            if (entries.containsKey(skill.code())) {
                throw new IllegalStateException("Duplicate skill code registered: " + skill.code());
            }
            if (!(skill instanceof SkillParameterCodec<?>)) {
                throw new IllegalStateException("Skill " + skill.code() + " must implement SkillParameterCodec");
            }
            entries.put(skill.code(), new SkillEntry(skill, (SkillParameterCodec<?>) skill));
        }
    }

    public Optional<SkillEntry> find(String code) {
        return code == null ? Optional.empty() : Optional.ofNullable(entries.get(code));
    }

    public SkillEntry require(String code) {
        return find(code).orElseThrow(() -> new IllegalArgumentException("Unknown skill code: " + code));
    }

    public Set<String> codes() {
        return entries.keySet();
    }

    public record SkillEntry(BusinessSkill<?, ?> skill, SkillParameterCodec<?> codec) {
        public SkillMetadata metadata() {
            return skill.metadata();
        }

        public boolean supportsAction(String actionCode) {
            return skill.metadata().supportsAction(actionCode);
        }

        public RiskLevel riskLevel(String actionCode) {
            return skill.metadata().riskLevel(actionCode);
        }
    }
}
