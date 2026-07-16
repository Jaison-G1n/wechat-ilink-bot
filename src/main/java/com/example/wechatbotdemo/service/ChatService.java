package com.example.wechatbotdemo.service;

public class ChatService {


    public static String chat(
            String text
    ){


        // 现在模拟AI


        if(text.contains("你好")){

            return "你好，我是AI助手";

        }


        if(text.contains("你是谁")){

            return "我是基于iLink的微信AI助手";

        }


        return "你说的是：" + text;


    }

}
