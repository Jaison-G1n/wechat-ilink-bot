package com.example.ilinkbot.skill.api;

import java.util.Map;

/** 将路由提取的参数 Map 反序列化为 Skill 的类型化 DTO；非法参数抛 IllegalArgumentException。 */
public interface SkillParameterCodec<P> {

    P fromParameters(Map<String, Object> parameters);
}
