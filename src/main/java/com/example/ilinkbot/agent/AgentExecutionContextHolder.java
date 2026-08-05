package com.example.ilinkbot.agent;

/** ThreadLocal 承载执行上下文；调用方必须在 finally 中 clear。业务代码不得直接访问 ThreadLocal。 */
public final class AgentExecutionContextHolder {

    private static final ThreadLocal<AgentExecutionContext> HOLDER = new ThreadLocal<>();

    private AgentExecutionContextHolder() {
    }

    public static void set(AgentExecutionContext context) {
        HOLDER.set(context);
    }

    public static AgentExecutionContext get() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
