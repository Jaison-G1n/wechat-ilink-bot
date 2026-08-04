package com.example.ilinkbot.routing;

import java.util.List;

/** 意图模型客户端抽象，测试可 mock。 */
@FunctionalInterface
public interface IntentModelClient {

    IntentRouteResult classify(String promptText, List<String> candidateSkills);
}
