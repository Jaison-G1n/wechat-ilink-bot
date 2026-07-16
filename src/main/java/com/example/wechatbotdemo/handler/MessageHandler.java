package com.example.wechatbotdemo.handler;

import com.openilink.ILinkClient;
import com.openilink.model.WeixinMessage;
import com.openilink.util.MessageHelper;

import  com.example.wechatbotdemo.service.ChatService;


public class MessageHandler {


    public static void handle(
            ILinkClient client,
            WeixinMessage msg
    ){


        // 提取文本
        String text =
                MessageHelper.extractText(msg);


        if(text == null || text.isEmpty()){

            return;

        }


        System.out.println(
                "收到消息:"
                        + text
        );


        // 调业务
        String reply =
                ChatService.chat(text);



        // 回复微信
        client.push(
                msg.getFromUserId(),
                reply
        );


    }

}
