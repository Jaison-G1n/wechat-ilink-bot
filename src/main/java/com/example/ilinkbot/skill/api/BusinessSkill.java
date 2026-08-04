package com.example.ilinkbot.skill.api;

import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.skill.runtime.session.SkillSession;

/**
 * 业务 Skill 公共协议。
 * Skill 不直接理解原始聊天历史，只接收已认证 RequestContext、已恢复/新建的
 * SkillSession 与明确类型参数 DTO；内部调用领域 Service，不操作 Repository。
 */
public interface BusinessSkill<P, R> {

    String code();

    int version();

    SkillMetadata metadata();

    SkillResult<R> handle(RequestContext context, SkillSession session, P parameters);
}
