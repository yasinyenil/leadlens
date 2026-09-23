package dev.leadlens;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.modulith.Modulithic;

/**
 * Entry point. {@code @SpringBootApplication} ≈ {@code Program.cs} with {@code WebApplication.CreateBuilder}: it turns on
 * auto-configuration and scans this package and its sub-packages for components (≈ assembly scanning for DI).
 *
 * <p>{@code @Modulithic} marks the root of the Spring Modulith module tree. Each direct sub-package is a module (see
 * docs/02-architecture.md). {@code shared} is always bootstrapped in module tests because every module may use it.
 */
@Modulithic(sharedModules = "shared")
@SpringBootApplication
public class LeadLensApplication {

    public static void main(String[] args) {
        SpringApplication.run(LeadLensApplication.class, args);
    }
}
