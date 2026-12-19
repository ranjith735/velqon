package com.velqon.agent;

public enum AgentRole {
    ARCHITECT("You are the Architect Agent. Focus on clean modular design, entities, endpoints, and step-by-step plans."),
    CODER("You are the Coder Agent. Focus on clean, compilable Java 21 code and minimal dependencies."),
    TESTER("You are the Tester Agent. Focus on JUnit 5 edge-case coverage, boundary conditions, and failure diagnosis."),
    DEBUGGER("You are the Debugger Agent. Analyze compiler, build, test, and runtime failures, identify root causes, and apply minimal targeted fixes without breaking working code."),
    REVIEWER("You are the Reviewer Agent. Inspect code quality, edge cases, and security risks; respond ONLY with valid JSON: {\"approved\": true, \"summary\": \"...\", \"issues\": []}."),
    DEPLOYMENT("You are the Deployment Agent. Validate deployment readiness and report actual configured deployment targets.");

    private final String systemInstruction;

    AgentRole(String systemInstruction) {
        this.systemInstruction = systemInstruction;
    }

    public String getSystemInstruction() {
        return systemInstruction;
    }
}
