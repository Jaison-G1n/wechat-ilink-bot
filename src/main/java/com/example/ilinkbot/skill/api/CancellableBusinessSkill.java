package com.example.ilinkbot.skill.api;

import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.skill.runtime.session.SkillSession;

/** 支持用户主动取消待确认或后台运行任务的 Skill。 */
public interface CancellableBusinessSkill<P, R> extends BusinessSkill<P, R> {

    SkillResult<R> cancel(RequestContext context, SkillSession session, P parameters);
}
