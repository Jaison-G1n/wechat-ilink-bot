package com.example.ilinkbot.router;

public record TextRouteResult(
        boolean handled,
        String reply
) {

    public static TextRouteResult handled(String reply) {
        return new TextRouteResult(true, reply);
    }

    public static TextRouteResult ignored() {
        return new TextRouteResult(false, "");
    }
}
