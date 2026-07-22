package com.example.ilinkbot.service.chat;

import com.example.ilinkbot.config.VoiceReplyProperties;
import com.example.ilinkbot.exception.LargeLanguageModelException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import jakarta.annotation.PostConstruct;
import java.time.Duration;

@Slf4j
@Service
public class LargeLanguageModelService
        implements ChatService {


    private static final String FALLBACK_REPLY =
            "AI服务暂时不可用，请稍后再试。";


    private final ChatClient chatClient;

    private final ChatClient voiceChatClient;

    private final VoiceReplyProperties voiceReplyProperties;



    public LargeLanguageModelService(

            @Qualifier("chatClient")
            ChatClient chatClient,

            @Qualifier("voiceChatClient")
            ChatClient voiceChatClient,

            VoiceReplyProperties voiceReplyProperties

    ){

        this.chatClient = chatClient;
        this.voiceChatClient = voiceChatClient;
        this.voiceReplyProperties = voiceReplyProperties;

    }



    @PostConstruct
    public void logVoiceReplyModelConfiguration(){

        VoiceReplyProperties.Llm llm =
                voiceReplyProperties.getLlm();


        log.info(
                "Voice model configured model={}",
                llm.getModel()
        );

    }





    @Override
    public String chat(String message){


        try {


            String result =
                    chatClient
                            .prompt()
                            .user(message)
                            .call()
                            .content();


            if(result == null){
                return FALLBACK_REPLY;
            }


            return result;


        }catch(Exception e){

            log.error(
                    "Chat LLM failed",
                    e
            );

            return FALLBACK_REPLY;
        }

    }





    @Override
    public String voiceChat(String message){


        try {


            String result =
                    voiceChatClient
                            .prompt()
                            .user(message)
                            .call()
                            .content();


            if(result==null){

                throw new LargeLanguageModelException(
                        "LLM_EMPTY_RESPONSE",
                        "empty response"
                );

            }


            return result;


        }catch(Exception e){


            log.error(
                    "Voice LLM failed",
                    e
            );


            throw new LargeLanguageModelException(
                    "LLM_PROVIDER_ERROR",
                    "voice LLM request failed",
                    e
            );

        }


    }


}