package com.example.ilinkbot.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "ilink.login-browser")
public class LoginBrowserProperties {

    private boolean enabled = true;

    /**
     * Optional Edge/Chrome executable. When empty, common installation paths are checked.
     */
    private String command = "";
}
