package com.ouc.academic;

import java.io.Console;
import java.util.Arrays;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class Application {
    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(Application.class);
        boolean bootstrap = Arrays.asList(args).contains("--bootstrap-admin");
        boolean demo = Arrays.asList(args).contains("--seed-demo");
        if (!bootstrap && !demo) {
            app.run(args);
            return;
        }
        app.setWebApplicationType(WebApplicationType.NONE);
        try (var context = app.run(args)) {
            if (demo) {
                String temporary = System.getenv("OUC_DEMO_PASSWORD");
                if (temporary == null) throw ApiError.bad("请通过本地演示启动器填写临时密码。");
                boolean seeded = context.getBean(DemoRecords.class).seed(temporary);
                System.out.println(seeded ? "Demo data imported." : "Demo data already exists.");
                return;
            }
            var auth = context.getBean(AuthService.class);
            auth.requireBootstrapAvailable();
            String usernameFromEnvironment = System.getenv("OUC_BOOTSTRAP_USERNAME");
            String passwordFromEnvironment = System.getenv("OUC_BOOTSTRAP_PASSWORD");
            if (usernameFromEnvironment != null && passwordFromEnvironment != null) {
                auth.bootstrap(usernameFromEnvironment, passwordFromEnvironment);
                return;
            }
            Console console = System.console();
            if (console == null) throw new IllegalStateException("请在真实终端中运行管理员初始化命令。");
            String username = console.readLine("First administrator username: ");
            char[] password = console.readPassword("Temporary password (at least 16 characters): ");
            if (password == null) throw new IllegalStateException("初始化已取消。");
            try {
                auth.bootstrap(username, new String(password));
                console.printf("Administrator created. Sign in to change the password and set up MFA.%n");
            } finally {
                Arrays.fill(password, '\0');
            }
        } catch (ApiError error) {
            System.err.println(error.getMessage());
            System.exit(1);
        }
    }
}
