package com.smeconsultant.ai;

/**
 * 语音转文字网关。
 */
public interface AsrGateway {

    /** 转写音频，返回整理后的文本。 */
    String transcribe(String profile, byte[] audio, String fileName, String mime);

    boolean isMock();
}
