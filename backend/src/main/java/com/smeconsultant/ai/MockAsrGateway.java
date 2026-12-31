package com.smeconsultant.ai;


/**
 * Mock ASR：返回确定性的演示转写文本（不联网）。
 */
public class MockAsrGateway implements AsrGateway {

    @Override
    public String transcribe(String profile, byte[] audio, String fileName, String mime) {
        int kb = audio == null ? 0 : audio.length / 1024;
        return """
                【演示转写】文件：%s（%dKB）
                转写内容（演示文本）：
                我们企业目前生产进度主要靠纸质台账，库存和订单数据对不上是常事。
                希望年内能把进销存系统上线，先解决库存不准的问题，再考虑和生产数据打通。
                预算方面希望分期投入，先做基础模块，见效后再扩展。
                ——以上为演示转写结果，未接入真实语音识别服务。
                """.formatted(fileName, kb);
    }

    @Override
    public boolean isMock() {
        return true;
    }
}
