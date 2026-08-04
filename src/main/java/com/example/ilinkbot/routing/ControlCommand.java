package com.example.ilinkbot.routing;

public record ControlCommand(ControlCommandType type, String actionKeyword) {

    public static ControlCommand none() {
        return new ControlCommand(ControlCommandType.NONE, null);
    }
}
