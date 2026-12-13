package com.jobbot.auto_job_mailer.config;

import com.jobbot.auto_job_mailer.bot.JobTelegramBot;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.telegram.telegrambots.meta.TelegramBotsApi;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.updatesreceivers.DefaultBotSession;

@Configuration
public class BotConfig {

    @Bean 
    public TelegramBotsApi telegramBotsApi(JobTelegramBot jobTelegramBot) throws TelegramApiException {
        TelegramBotsApi api = new TelegramBotsApi(DefaultBotSession.class);
        api.registerBot(jobTelegramBot);
        System.out.println("Telegram Bot Successfully Registered! ");
        return api;
    }
    
}
