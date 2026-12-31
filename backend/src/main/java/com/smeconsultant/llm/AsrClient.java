package com.smeconsultant.llm;

/**
 * 语音转文字（ASR）客户端抽象。
 */
public interface AsrClient {

    /** 转写音频，返回整理后的文本。 */
    String transcribe(String profile, byte[] audio, String fileName, String mime);

    boolean isMock();
}
