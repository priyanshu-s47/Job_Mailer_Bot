package com.jobbot.auto_job_mailer.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.InputStream;

@SuppressWarnings("null")
@Service
public class PdfService {


    public String extractResumeText(String resumeFilename){
        try (InputStream is = new ClassPathResource("resumes/" + resumeFilename).getInputStream();
        PDDocument document = Loader.loadPDF(is.readAllBytes())) {
            return new PDFTextStripper().getText(document);
        } catch (Exception e){
            System.err.println("Error reading resumes/" + resumeFilename + ": " + e.getMessage());
            return "Priyanshu Sharma - Software Engineer (Java, Spring Boot, Next.js, React, MySQL, PostgreSQL)";
        }
    }

    public String extractTextFromFile(File pdfFile) throws Exception {
        try (PDDocument document = Loader.loadPDF(pdfFile)) {
            return new PDFTextStripper().getText(document);
        }
    }
}
