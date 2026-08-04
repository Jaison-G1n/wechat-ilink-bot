package com.example.ilinkbot.skill.api;

import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.skill.runtime.session.SkillSession;

/** 需要显式确认后才能执行写操作的 Skill。 */
public interface ConfirmableBusinessSkill<P, R> extends BusinessSkill<P, R> {

    SkillResult<R> executeConfirmed(RequestContext context, SkillSession session, P parameters);
}
