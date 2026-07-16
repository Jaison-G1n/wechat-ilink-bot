package com.example.wechatbotdemo;

import com.example.wechatbotdemo.handler.MessageHandler;
import com.openilink.ILinkClient;
import com.openilink.auth.LoginCallbacks;
import com.openilink.model.response.LoginResult;
import com.openilink.util.MessageHelper;

import com.openilink.monitor.MonitorOptions;

import java.util.concurrent.atomic.AtomicBoolean;

public class WechatbotdemoApplication {

	public static void main(String[] args) {


		ILinkClient client =
				ILinkClient.builder()
						.token("")
						.build();


		// 登录
		LoginResult result =
				client.loginWithQR(new LoginCallbacks() {

					@Override
					public void onQRCode(String url) {
						System.out.println(
								"请扫码: " + url
						);
					}


					@Override
					public void onScanned() {
						System.out.println(
								"已扫码，请确认登录..."
						);
					}
				});


		if (!result.isConnected()) {

			System.err.println(
					"登录失败"
			);

			return;
		}


		System.out.println(
				"Bot连接成功 BotID="
						+ result.getBotId()
		);


		AtomicBoolean stop =
				new AtomicBoolean(false);


		Runtime.getRuntime()
				.addShutdownHook(
						new Thread(() -> stop.set(true))
				);


		// 消息监听
		client.monitor(msg -> {


			MessageHandler.handle(
					client,
					msg
			);


		}, null, stop);


	}
}
