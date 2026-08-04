package com.example.ilinkbot.skill.api;

import com.example.ilinkbot.routing.ExpectedInputSchema;
import java.util.List;

/** Skill 声明每个 action 等待的输入字段，供 ExpectedInputMatcher 本地匹配。 */
public interface SkillInputSchemaProvider {

    List<ExpectedInputSchema> expectedInputs(String actionCode);
}
