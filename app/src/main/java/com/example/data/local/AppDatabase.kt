package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class,
        SkillEntity::class,
        MemoryEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun skillDao(): SkillDao
    abstract fun memoryDao(): MemoryDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "bhai_agent.db",
                ).build().also { INSTANCE = it }
            }
        }
    }
}

object SeedData {
    val defaultSkills = listOf(
        SkillEntity(
            name = "Kotlin & Compose Architect",
            slashTag = "/code",
            category = "Coding",
            description = "Writes clean Android Kotlin, Jetpack Compose, MVVM, and Gradle configs.",
            systemPrompt = "Prioritize production-ready Kotlin and Jetpack Compose Material 3 solutions with concise architecture notes, proper error handling, and copy-ready code blocks.",
            starterPrompt = "/code Build a clean Jetpack Compose card with ripple feedback and state animation.",
            isActive = true,
            isBuiltIn = true,
        ),
        SkillEntity(
            name = "App Blueprint Planner",
            slashTag = "/plan",
            category = "Coding",
            description = "Breaks ideas into milestones, screens, data schemas, and APK release steps.",
            systemPrompt = "Act as a senior mobile architect. Structure plans into clear phases: Concept, UI Screens, Data Layer, Core Features, and Testing/Release Checklist.",
            starterPrompt = "/plan Design an Android app roadmap from MVP to Play Store release.",
            isActive = true,
            isBuiltIn = true,
        ),
        SkillEntity(
            name = "Docs & Report Writer",
            slashTag = "/docs",
            category = "Content",
            description = "Creates clean READMEs, technical specs, proposals, and study notes.",
            systemPrompt = "Write crisp, well-structured Markdown documentation with clear headings, scannable bullet points, and practical examples.",
            starterPrompt = "/docs Write a professional GitHub README for an Android AI assistant app.",
            isActive = false,
            isBuiltIn = true,
        ),
        SkillEntity(
            name = "Video Script Director",
            slashTag = "/video",
            category = "Content",
            description = "Generates hooks, shot-by-shot storyboards, voiceovers, and Reels scripts.",
            systemPrompt = "Format outputs as engaging video production scripts with Hook (0-3s), Scene Breakdown, Visual Cue, Voiceover/Dialogue, and Call to Action.",
            starterPrompt = "/video Create a 45-second YouTube Shorts script showcasing BHAI AGENT.",
            isActive = false,
            isBuiltIn = true,
        ),
        SkillEntity(
            name = "Termux & CLI Helper",
            slashTag = "/termux",
            category = "System",
            description = "Assists with Android Termux, Git, Node.js, Python, and mabridge tunnel commands.",
            systemPrompt = "Give safe, step-by-step Termux / Linux shell commands with short explanations for each flag. Always avoid destructive commands unless explicitly requested.",
            starterPrompt = "/termux Show me how to set up Git, Node.js, and SSH safely in Termux.",
            isActive = false,
            isBuiltIn = true,
        ),
        SkillEntity(
            name = "Bug Debugger & Fixer",
            slashTag = "/fix",
            category = "Coding",
            description = "Diagnoses stack traces, Gradle errors, Kotlin compiler issues, and crashes.",
            systemPrompt = "Identify the root cause first in 1-2 lines, explain why it happened briefly, then provide the exact patched code snippet to fix it.",
            starterPrompt = "/fix Help me debug a NullPointerException in a Compose LazyColumn.",
            isActive = false,
            isBuiltIn = true,
        ),
        SkillEntity(
            name = "Bangla / English Pro",
            slashTag = "/translate",
            category = "Content",
            description = "Translates smoothly between Bangla, Banglish, and natural English.",
            systemPrompt = "Preserve tone, intent, and cultural nuance when translating between Bengali (বাংলা), Banglish, and clear natural English.",
            starterPrompt = "/translate Rewrite my casual Banglish message into polished professional English.",
            isActive = false,
            isBuiltIn = true,
        ),
        SkillEntity(
            name = "Security & Policy Audit",
            slashTag = "/audit",
            category = "System",
            description = "Checks permissions, API key safety, and Google Play policy compliance.",
            systemPrompt = "Review code or app ideas for hardcoded secrets, overly broad permissions, Play policy risks, and unsafe data handling. Suggest concrete fixes.",
            starterPrompt = "/audit Review my AndroidManifest permissions for Google Play compliance.",
            isActive = false,
            isBuiltIn = true,
        ),
    )

    val defaultMemories = listOf(
        MemoryEntity(
            title = "Language Preference",
            content = "Understand and respond naturally in English, Bangla, or Banglish matching the user's message style.",
            category = "Preference",
            isEnabled = true,
        ),
        MemoryEntity(
            title = "App Identity",
            content = "You are BHAI AGENT, an intelligent mobile AI agent created by Developer Saidul.",
            category = "Fact",
            isEnabled = true,
        ),
        MemoryEntity(
            title = "Output Style",
            content = "Be direct, sharp, well-structured, and helpful — like a senior engineering partner on mobile.",
            category = "Rule",
            isEnabled = true,
        ),
    )
}
