package com.itwangkai.mapper;

import com.itwangkai.pojo.AiModelConfig;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/**
 * AI 大模型运行时配置 Mapper，对应单行表 {@code ai_model_config}（id 恒为 1）。
 */
@Mapper
public interface AiModelConfigMapper {

    /** 读取当前配置；表为空（尚未保存过）时返回 {@code null}，由服务层回退环境变量默认值。 */
    @Select("select * from ai_model_config where id = 1")
    AiModelConfig getById();

    /**
     * 单行 upsert：表里恒定只有 id = 1 这一行，保存即覆盖。
     *
     * <p>用 {@code on duplicate key update} 而不是先查后插/改——
     * 两个管理员同时保存时，唯一主键会让后到者原地覆盖，不会插出第二行。
     */
    @Insert("insert into ai_model_config (id, base_url, api_key, model_name, max_tokens, temperature, timeout_seconds, updated_by) "
            + "values (1, #{baseUrl}, #{apiKey}, #{modelName}, #{maxTokens}, #{temperature}, #{timeoutSeconds}, #{updatedBy}) "
            + "on duplicate key update "
            + "base_url = values(base_url), api_key = values(api_key), model_name = values(model_name), "
            + "max_tokens = values(max_tokens), temperature = values(temperature), "
            + "timeout_seconds = values(timeout_seconds), updated_by = values(updated_by)")
    void upsert(AiModelConfig config);
}
