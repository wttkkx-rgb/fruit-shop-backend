package com.itwangkai.mapper;

import com.itwangkai.pojo.AiPrompt;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface AiPromptMapper {

    @Select("select * from ai_prompt where enabled = true " +
            "and (merchant_id = #{merchantId} or merchant_id is null) order by sort_order")
    List<AiPrompt> listEnabled(String merchantId);
}
