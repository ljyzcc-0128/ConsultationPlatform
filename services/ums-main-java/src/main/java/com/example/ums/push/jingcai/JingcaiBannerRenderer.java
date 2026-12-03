package com.example.ums.push.jingcai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 晶彩卡片封面图渲染器。
 *
 * <p>用 JDK 自带 Graphics2D 把品牌底色（对角渐变）+ 应用名 / 栏目名 / 日期
 * 合成为 PNG 字节，不引入任何第三方图形依赖，供卡片顶部整幅封面使用。
 *
 * <p>中文字体：不内嵌字体文件，而是按字体名从 JVM 可选字体中挑选带中文字形的字体
 * （本地 macOS 命中 PingFang，生产镜像安装 Noto CJK 后命中 Noto Sans CJK SC），
 * 均找不到时退化为逻辑字体（可能渲染为方块，此时生产镜像需补装中文字体包）。
 */
@Component
public class JingcaiBannerRenderer {

    private static final Logger log = LoggerFactory.getLogger(JingcaiBannerRenderer.class);

    /** 封面尺寸（钉钉卡片正文宽约 340dp，2x 渲染保证清晰度） */
    private static final int WIDTH = 720;
    private static final int HEIGHT = 220;

    private static final DateTimeFormatter MD_FMT = DateTimeFormatter.ofPattern("M月d日");

    /** 候选中文字体（按可用性顺序挑选，命中即用） */
    private static final String[] FONT_CANDIDATES = {
            "Noto Sans CJK SC", "Source Han Sans SC", "Source Han Sans CN",
            "PingFang SC", "Hiragino Sans GB", "Microsoft YaHei",
            "WenQuanYi Zen Hei", "WenQuanYi Micro Hei", "Arial Unicode MS",
            "SansSerif"
    };

    /** 每日精选封面（资讯每日精选卡片） */
    public byte[] renderDailyDigest() {
        return render("储能资讯平台", "每日精选", dateLine());
    }

    /** 供应链日报封面（供应链卡片） */
    public byte[] renderSupplyDigest() {
        return render("储能资讯平台", "供应链日报", dateLine());
    }

    /** 副标题：M月d日 周X ｜ 今日重点资讯 */
    private String dateLine() {
        LocalDate now = LocalDate.now();
        return now.format(MD_FMT) + " " + weekdayCn(now) + " ｜ 今日重点资讯";
    }

    private String weekdayCn(LocalDate date) {
        return switch (date.getDayOfWeek()) {
            case MONDAY -> "周一";
            case TUESDAY -> "周二";
            case WEDNESDAY -> "周三";
            case THURSDAY -> "周四";
            case FRIDAY -> "周五";
            case SATURDAY -> "周六";
            case SUNDAY -> "周日";
        };
    }

    /**
     * 合成封面 PNG。
     *
     * @param appName  顶部应用名（如「储能资讯平台」）
     * @param headline 主标题（如「每日精选」）
     * @param subtitle 副标题（日期行）
     * @return PNG 字节；渲染失败返回 null（调用方跳过封面）
     */
    public byte[] render(String appName, String headline, String subtitle) {
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            // 背景：左上深墨绿 → 右下品牌绿 的对角渐变
            g.setPaint(new GradientPaint(0, 0, new Color(0x0A2A24), WIDTH, HEIGHT, new Color(0x14A97C)));
            g.fillRect(0, 0, WIDTH, HEIGHT);

            // 右上角半透明装饰圆
            g.setColor(new Color(255, 255, 255, 26));
            g.fillOval(WIDTH - 190, -80, 280, 280);

            // 应用名（左侧绿色竖条 + 白字）
            g.setColor(new Color(0x4ADE80));
            g.fillRoundRect(40, 38, 8, 28, 4, 4);
            g.setColor(new Color(255, 255, 255, 230));
            g.setFont(font(Font.BOLD, 26));
            g.drawString(appName, 62, 61);

            // 主标题
            g.setColor(Color.WHITE);
            g.setFont(font(Font.BOLD, 64));
            g.drawString(headline, 38, 152);

            // 副标题
            g.setColor(new Color(255, 255, 255, 220));
            g.setFont(font(Font.PLAIN, 22));
            g.drawString(subtitle, 40, 192);
        } finally {
            g.dispose();
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (Exception e) {
            log.warn("封面图渲染失败，本次不附封面: {}", e.getMessage());
            return null;
        }
    }

    /** 挑选可显示中文的字体（按候选名依次探测），找不到退化为逻辑 SansSerif */
    private Font font(int style, int size) {
        for (String name : FONT_CANDIDATES) {
            Font f = new Font(name, style, size);
            if (f.canDisplay('储') && f.canDisplay('每')) {
                return f;
            }
        }
        return new Font(Font.SANS_SERIF, style, size);
    }
}
