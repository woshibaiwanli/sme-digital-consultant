package com.smeconsultant.agent;

import java.util.Map;

/**
 * 智能体工具协议：实现类注册为 Spring Bean 后自动进入 {@link ToolRegistry}。
 * 约定：name 全局唯一（小写下划线）；execute 返回给模型看的"观察结果"文本（建议紧凑 JSON），
 * 失败时抛出异常或返回以 "ERROR:" 开头的文本，由注册表统一标记 success=false。
 */
public interface AgentTool {

    String name();

    /** 一句话说明（会放进系统提示词，告诉模型这个工具能干什么、什么时候用）。 */
    String description();

    /** 参数说明（会放进系统提示词，建议给出 JSON 示例）。 */
    String argsSpec();

    String execute(Map<String, Object> args, ToolContext ctx) throws Exception;
}
