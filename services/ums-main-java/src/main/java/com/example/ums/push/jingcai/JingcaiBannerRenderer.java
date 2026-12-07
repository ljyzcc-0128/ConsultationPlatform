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
import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 晶彩卡片封面图渲染器。
 *
 * <p>用 JDK 自带 Graphics2D 把浅蓝色背景（水平渐变）+ 右侧实景配图（光伏 / 风机 / 储能集装箱，
 * 见 classpath:/jingcai/banner-photo.png）+ 绿色图标 + 应用名 / 栏目名 / 日期
 * 合成为 PNG 字节，不引入任何第三方图形依赖，供卡片顶部整幅封面使用。
 *
 * <p>中文字体：不内嵌字体文件，而是按字体名从 JVM 可选字体中挑选带中文字形的字体
 * （本地 macOS 命中 PingFang，生产镜像安装 Noto CJK 后命中 Noto Sans CJK SC），
 * 均找不到时退化为逻辑字体（可能渲染为方块，此时生产镜像需补装中文字体包）。
 */
@Component
public class JingcaiBannerRenderer {

    private static final Logger log = LoggerFactory.getLogger(JingcaiBannerRenderer.class);

    /** 封面尺寸（对齐钉钉 Image header 变体 320×200，2x 渲染保证清晰度） */
    private static final int WIDTH = 640;
    private static final int HEIGHT = 400;

    private static final DateTimeFormatter MD_FMT = DateTimeFormatter.ofPattern("M月d日");

    /** 候选中文字体（按可用性顺序挑选，命中即用） */
    private static final String[] FONT_CANDIDATES = {
            "Noto Sans CJK SC", "Source Han Sans SC", "Source Han Sans CN",
            "PingFang SC", "Hiragino Sans GB", "Microsoft YaHei",
            "WenQuanYi Zen Hei", "WenQuanYi Micro Hei", "Arial Unicode MS",
            "SansSerif"
    };

    /** 封面右侧实景配图（光伏 / 风机 / 储能集装箱），缺失时为 null（跳过配图） */
    private static final BufferedImage PHOTO = loadPhoto();

    private static BufferedImage loadPhoto() {
        try (InputStream in = JingcaiBannerRenderer.class.getResourceAsStream("/jingcai/banner-photo.png")) {
            if (in == null) {
                log.warn("封面配图缺失（classpath:/jingcai/banner-photo.png），本次不渲染右侧实景图");
                return null;
            }
            return ImageIO.read(in);
        } catch (IOException e) {
            log.warn("封面配图读取失败，本次不渲染右侧实景图: {}", e.getMessage());
            return null;
        }
    }

    /** 每日精选封面（资讯每日精选卡片） */
    public byte[] renderDailyDigest() {
        return render("储能资讯平台", "每日精选", dateLine());
    }

    /** 供应链日报封面（供应链卡片） */
    public byte[] renderSupplyDigest() {
        return render("储能资讯平台", "供应链日报", dateLine());
    }

    /** 副标题：M月d日 周X | 今日重点资讯 */
    private String dateLine() {
        LocalDate now = LocalDate.now();
        return now.format(MD_FMT) + " " + weekdayCn(now) + " | 今日重点资讯";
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

            // 背景：左侧浅蓝 → 右侧白 的水平渐变（对齐设计稿浅色主题）
            g.setPaint(new GradientPaint(0, 0, new Color(0xE4F0FE), WIDTH, 0, new Color(0xFFFFFF)));
            g.fillRect(0, 0, WIDTH, HEIGHT);

            // 右侧实景配图（光伏 / 风机 / 储能集装箱），左缘横向渐隐融进底色
            if (PHOTO != null) {
                int dx = 296;
                int dw = WIDTH - dx;
                double targetAspect = dw / (double) HEIGHT;
                double srcAspect = PHOTO.getWidth() / (double) PHOTO.getHeight();
                int sx, sy, sw, sh;
                if (srcAspect > targetAspect) {
                    sh = PHOTO.getHeight();
                    sw = (int) (sh * targetAspect);
                    sx = (PHOTO.getWidth() - sw) / 2;
                    sy = 0;
                } else {
                    sw = PHOTO.getWidth();
                    sh = (int) (sw / targetAspect);
                    sx = 0;
                    sy = (PHOTO.getHeight() - sh) / 2;
                }
                g.drawImage(PHOTO, dx, 0, dx + dw, HEIGHT, sx, sy, sx + sw, sy + sh, null);

                // 左缘 130px 由底色渐隐到透明，避免拼接硬边
                g.setPaint(new GradientPaint(dx, 0, new Color(0xF0F7FF), dx + 130, 0,
                        new Color(255, 255, 255, 0)));
                g.fillRect(dx, 0, 130, HEIGHT);
            }

            // 应用名（左侧绿色闪电图标 + 绿色字）
            paintBolt(g, 44, 118, 30, 38, new Color(0x2FB463));
            g.setColor(new Color(0x1E9B58));
            g.setFont(font(Font.BOLD, 28));
            g.drawString(appName, 92, 150);

            // 主标题（深色）
            g.setColor(new Color(0x1B2A4A));
            g.setFont(font(Font.BOLD, 64));
            g.drawString(headline, 44, 290);

            // 副标题（灰蓝）
            g.setColor(new Color(0x64748B));
            g.setFont(font(Font.PLAIN, 24));
            g.drawString(subtitle, 46, 344);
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

    /** 绘制绿色闪电图标（储能主题；x/y 为包围盒左上角，w/h 为包围盒尺寸） */
    private void paintBolt(Graphics2D g, int x, int y, int w, int h, Color color) {
        java.awt.Polygon bolt = new java.awt.Polygon();
        bolt.addPoint(x + (int) (w * 0.62), y);
        bolt.addPoint(x, y + (int) (h * 0.55));
        bolt.addPoint(x + (int) (w * 0.46), y + (int) (h * 0.55));
        bolt.addPoint(x + (int) (w * 0.36), y + h);
        bolt.addPoint(x + w, y + (int) (h * 0.42));
        bolt.addPoint(x + (int) (w * 0.56), y + (int) (h * 0.42));
        g.setColor(color);
        g.fillPolygon(bolt);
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
