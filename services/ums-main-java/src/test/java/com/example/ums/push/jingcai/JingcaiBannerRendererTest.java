package com.example.ums.push.jingcai;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 晶彩卡片封面图渲染器单元测试：只断言产出为合法 PNG 且尺寸正确，
 * 不校验像素内容（字体在不同环境可能不同）。
 */
class JingcaiBannerRendererTest {

    private final JingcaiBannerRenderer renderer = new JingcaiBannerRenderer();

    @Test
    @DisplayName("每日精选封面：产出非空合法 PNG，尺寸 720x220")
    void renderDailyDigest() throws Exception {
        byte[] png = renderer.renderDailyDigest();
        assertThat(png).isNotNull().isNotEmpty();

        BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
        assertThat(image).isNotNull();
        assertThat(image.getWidth()).isEqualTo(720);
        assertThat(image.getHeight()).isEqualTo(220);
    }

    @Test
    @DisplayName("供应链日报封面：产出非空合法 PNG")
    void renderSupplyDigest() throws Exception {
        byte[] png = renderer.renderSupplyDigest();
        assertThat(png).isNotNull().isNotEmpty();
        assertThat(ImageIO.read(new ByteArrayInputStream(png))).isNotNull();
    }
}
