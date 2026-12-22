package com.proff.backend.gemini;

record GeminiRequest(String model, String input, boolean store) {
    @Override
    public String toString() {
        return "GeminiRequest[model=" + model + ", store=" + store + "]";
    }
}
