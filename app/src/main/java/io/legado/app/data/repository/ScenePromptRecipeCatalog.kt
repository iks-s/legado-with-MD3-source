package io.legado.app.data.repository

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class PoseRecipe(val id: String = "", val `体系`: String = "", val 分类: String = "", val `姿势名称`: String = "", val 角度: String = "")
@Serializable
private data class CharacterRecipe(val id: String = "", val 姓名: String = "", val 发型: String = "", val `穿搭摘要`: String = "", val 标签: List<String> = emptyList(), val 色卡: List<String> = emptyList())
@Serializable
private data class CostumeRecipe(val id: String = "", val 分类: String = "", val `服装名称`: String = "", val 标签: List<String> = emptyList())
@Serializable
private data class PortraitRecipe(val id: String = "", val 分区: String = "", val 发长: String = "", val `发型名称`: String = "", val 标题: String = "")

internal class ScenePromptRecipeCatalog(context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val assets = context.assets

    private inline fun <reified T> load(name: String): List<T> = runCatching {
        assets.open("scene-prompt-recipes/$name").bufferedReader().use { json.decodeFromString<List<T>>(it.readText()) }
    }.getOrDefault(emptyList())

    private val poses by lazy { load<PoseRecipe>("pose-zh.json") }
    private val characters by lazy { load<CharacterRecipe>("character-zh.json") }
    private val costumes by lazy { load<CostumeRecipe>("costume-zh.json") }
    private val portraits by lazy { load<PortraitRecipe>("portrait-zh.json") }

    fun rules(settings: io.legado.app.domain.model.SceneMediaSettings): List<String> = buildList {
        settings.poseRecipeId.takeIf(String::isNotBlank)?.let { id -> poses.firstOrNull { it.id == id }?.let { add("姿势配方：${it.`姿势名称`}；分类：${it.分类}；角度：${it.角度}；体系：${it.`体系`}") } }
        settings.costumeRecipeId.takeIf(String::isNotBlank)?.let { id -> costumes.firstOrNull { it.id == id }?.let { add("服装配方：${it.`服装名称`}；分类：${it.分类}；细节：${it.标签.joinToString("、")}") } }
        settings.portraitRecipeId.takeIf(String::isNotBlank)?.let { id -> portraits.firstOrNull { it.id == id }?.let { add("人像配方：${it.标题}；分区：${it.分区}；发长：${it.发长}；发型：${it.`发型名称`}") } }
        settings.characterRecipeId.takeIf(String::isNotBlank)?.let { id -> characters.firstOrNull { it.id == id }?.let { add("角色设计配方：${it.姓名}；发型：${it.发型}；穿搭：${it.`穿搭摘要`}；标签：${it.标签.joinToString("、")}；配色：${it.色卡.joinToString("、")}") } }
    }
}
