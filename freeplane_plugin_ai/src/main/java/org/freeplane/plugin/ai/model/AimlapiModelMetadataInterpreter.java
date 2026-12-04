package org.freeplane.plugin.ai.model;

public class AimlapiModelMetadataInterpreter implements OpenAIModelMetadataInterpreter {
    static final String CHAT_COMPLETIONS_TYPE = "openai/chat-completions";

    @Override
    public AIModelCapabilities interpret(OpenAIModelItem modelItem) {
        if (modelItem == null || modelItem.getType() == null) {
            return AIModelCapabilities.UNKNOWN;
        }
        CapabilitySupport textOutput = modelItem.getType().equalsIgnoreCase(CHAT_COMPLETIONS_TYPE)
            ? CapabilitySupport.SUPPORTED
            : CapabilitySupport.UNSUPPORTED;
        return new AIModelCapabilities(textOutput, CapabilitySupport.UNKNOWN);
    }
}
