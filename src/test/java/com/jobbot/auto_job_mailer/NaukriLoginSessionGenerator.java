package com.jobbot.auto_job_mailer;

import com.microsoft.playwright.*;
import java.nio.file.Paths;

public class NaukriLoginSessionGenerator {
    public static void main(String[] args){
        try(Playwright playwright = Playwright.create()) {
            // Visible browser will be open so you could login 
            Browser browser = playwright.chromium().launch(
                new BrowserType.LaunchOptions().setHeadless(false)
            );
            BrowserContext context = browser.newContext();
            Page page = context.newPage();

            page.navigate("https://naukri.com");

            System.out.println("===========================================================");
            System.out.println("Please Login with your Naukri.com id on browser............");
            System.out.println("You have only 60 seconds complete the (OTP/CAPTCHA).");
            System.out.println("============================================================");

            // wait for 120 seconds until you complete login
            page.waitForTimeout(120000);

            // Save the login cookies or session state
            context.storageState(
                new BrowserContext.StorageStateOptions().setPath(Paths.get("naukri-auth.json"))
            );

            System.out.println("SUCCESS! naukri-auth.json file is saved on the project row");
            browser.close();
        }
    }

}