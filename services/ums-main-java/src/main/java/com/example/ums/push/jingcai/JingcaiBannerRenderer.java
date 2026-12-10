package com.example.ums.push.jingcai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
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
import java.util.ArrayList;
import java.util.List;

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

    /** 卡片头图输出尺寸（640×320，2:1；与 image 模块 ratio 一致；像素宽度减半避免把卡片撑宽） */
    private static final int COMPACT_W = 640;
    private static final int COMPACT_H = 320;

    /** 头图绘制画布（2 倍分辨率，先按 1280×640 绘制再降采样输出，保证排版坐标不变、文字清晰） */
    private static final int COMPACT_DRAW_W = 1280;
    private static final int COMPACT_DRAW_H = 640;

    /**
     * 标准卡片头图（输出 640×320，2:1）：整幅铺满——左侧浅蓝渐变 + 文字 + 右侧实景配图，
     * 无右侧留白，内容占满整个 2:1 画布。先按 1280×640 绘制再降采样到 640×320：
     * 排版坐标不变，仅把 PNG 像素宽度减半，避免 autoLayout=false 时头图把卡片撑宽。
     *
     * @return PNG 字节；渲染失败返回 null（调用方跳过该头图）
     */
    public byte[] renderCompactDigest() {
        BufferedImage canvas = new BufferedImage(COMPACT_DRAW_W, COMPACT_DRAW_H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            // 整幅铺满：左浅蓝 → 右白水平渐变（不再保留右侧留白）
            g.setPaint(new GradientPaint(0, 0, new Color(0xE4F0FE), COMPACT_DRAW_W, 0, new Color(0xFFFFFF)));
            g.fillRect(0, 0, COMPACT_DRAW_W, COMPACT_DRAW_H);
            // 实景照片：右侧约 48% 宽、满高（左缘渐隐融进底色）
            int photoX = COMPACT_DRAW_W * 52 / 100;
            drawPhoto(g, photoX, 0, COMPACT_DRAW_W - photoX, COMPACT_DRAW_H);

            paintBolt(g, 64, 236, 44, 54, new Color(0x2FB463));
            g.setColor(new Color(0x1E9B58));
            g.setFont(font(Font.BOLD, 42));
            g.drawString("储能资讯平台", 124, 282);

            g.setColor(new Color(0x1B2A4A));
            g.setFont(font(Font.BOLD, 100));
            g.drawString("每日精选", 64, 430);

            g.setColor(new Color(0x64748B));
            g.setFont(font(Font.PLAIN, 32));
            g.drawString(dateLine(), 66, 520);
        } finally {
            g.dispose();
        }
        // 降采样到 640×320 输出
        BufferedImage image = new BufferedImage(COMPACT_W, COMPACT_H, BufferedImage.TYPE_INT_RGB);
        Graphics2D sg = image.createGraphics();
        try {
            sg.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            sg.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            sg.drawImage(canvas, 0, 0, COMPACT_W, COMPACT_H, null);
        } finally {
            sg.dispose();
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (Exception e) {
            log.warn("头图渲染失败，本次不附头图: {}", e.getMessage());
            return null;
        }
    }

    /** 序号徽标画布尺寸（方形，圆形底色居中） */
    private static final int BADGE_SIZE = 120;

    /** 序号徽标配色（对齐设计稿：橙 / 蓝 / 绿） */
    private static final Color[] BADGE_COLORS = {
            new Color(0xF97316), new Color(0x2F80ED), new Color(0x18B76A)
    };

    /**
     * 生成序号徽标 PNG（橙 / 蓝 / 绿圆形底色 + 白色序号），供互动卡片 markdown 的 {@code icon}
     * 前置图标使用，替代整卡图里手绘的圆形序号徽标。
     *
     * @param no 序号（从 1 开始，循环取橙 / 蓝 / 绿三色）
     * @return PNG 字节；渲染失败返回 null（调用方跳过该图标）
     */
    public byte[] renderBadge(int no) {
        BufferedImage image = new BufferedImage(BADGE_SIZE, BADGE_SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(BADGE_COLORS[(no - 1) % BADGE_COLORS.length]);
            g.fillOval(6, 6, BADGE_SIZE - 12, BADGE_SIZE - 12);
            g.setColor(Color.WHITE);
            g.setFont(font(Font.BOLD, 64));
            FontMetrics fm = g.getFontMetrics();
            String s = String.valueOf(no);
            g.drawString(s, (BADGE_SIZE - fm.stringWidth(s)) / 2,
                    (BADGE_SIZE + fm.getAscent() - fm.getDescent()) / 2);
        } finally {
            g.dispose();
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (Exception e) {
            log.warn("序号徽标渲染失败: {}", e.getMessage());
            return null;
        }
    }

    /** 绘制右侧实景配图（等比裁切铺满目标框，左缘渐隐融进底色） */
    private void drawPhoto(Graphics2D g, int dx, int dy, int dw, int dh) {
        if (PHOTO == null) {
            return;
        }
        double targetAspect = dw / (double) dh;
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
        g.drawImage(PHOTO, dx, dy, dx + dw, dy + dh, sx, sy, sx + sw, sy + sh, null);
        g.setPaint(new GradientPaint(dx, dy, new Color(0xF0F7FF), dx + 130, dy,
                new Color(255, 255, 255, 0)));
        g.fillRect(dx, dy, 130, dh);
    }

    /** 副标题：M月d日 周X | 今日重点资讯（头图内日期行） */
    public String dateLine() {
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

    /** 资讯每日精选「整卡图」尺寸：头图 + N 条资讯纵向拼接（宽度 2x，保证清晰度） */
    private static final int CARD_WIDTH = 700;
    private static final int CARD_HEADER_H = 300;

    /**
     * 资讯每日精选整卡图：浅蓝头图（⚡ + 储能资讯平台 + 每日精选 + 日期行 + 右侧实景）
     * 下方依次为精选资讯（橙 / 蓝 / 绿圆形序号徽标 + 单行加粗标题 + 灰色「来源（标签）· 时间」副行）。
     *
     * <p>行样式对齐互动卡片设计稿（图二样式）：标题单行、超出以「…」省略、无右侧箭头，
     * 副行取来源 / 分类标签 / 发布时间；画布宽度固定 700（图一尺寸），高度随行数自适应。
     *
     * <p>底部「资讯中心 / 分析中心」按钮不在此图内：由机器人 action card 原生按钮承担
     * （见 {@code JingcaiCardSender#sendCardImage}，可点击跳转）。
     *
     * @param items 精选资讯条目（通常 3 条）；为空时返回 null（调用方跳过）
     */
    public byte[] renderNewsCard(List<NewsDigestService.DigestItem> items) {
        if (items == null || items.isEmpty()) {
            return null;
        }
        Color[] badgeColors = {new Color(0xF97316), new Color(0x2F80ED), new Color(0x18B76A)};
        Font titleFont = font(Font.BOLD, 26);
        Font subFont = font(Font.PLAIN, 22);
        int textX = 112;
        int textMaxWidth = CARD_WIDTH - textX - 40;
        int rowHeight = 88;

        // 1) 预测量：标题单行省略；副行 = 来源（标签）· 时间
        String[] titles = new String[items.size()];
        String[] subs = new String[items.size()];
        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        Graphics2D pg = probe.createGraphics();
        try {
            pg.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            pg.setFont(titleFont);
            FontMetrics tfm = pg.getFontMetrics();
            pg.setFont(subFont);
            FontMetrics sfm = pg.getFontMetrics();
            for (int i = 0; i < items.size(); i++) {
                NewsDigestService.DigestItem it = items.get(i);
                titles[i] = ellipsize(tfm, safe(it.title()), textMaxWidth);
                subs[i] = ellipsize(sfm, subtitle(it), textMaxWidth);
            }
        } finally {
            pg.dispose();
        }

        int height = CARD_HEADER_H + 16 + items.size() * rowHeight + 12;
        BufferedImage image = new BufferedImage(CARD_WIDTH, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, CARD_WIDTH, height);

            // 2) 头图
            paintCardHeader(g);

            // 3) 资讯行
            int y = CARD_HEADER_H + 16;
            for (int i = 0; i < items.size(); i++) {
                int rowTop = y;
                int centerY = rowTop + rowHeight / 2;

                // 圆形序号徽标
                g.setColor(badgeColors[i % badgeColors.length]);
                g.fillOval(64 - 22, centerY - 22, 44, 44);
                g.setColor(Color.WHITE);
                g.setFont(font(Font.BOLD, 30));
                FontMetrics bfm = g.getFontMetrics();
                String no = String.valueOf(i + 1);
                g.drawString(no, 64 - bfm.stringWidth(no) / 2,
                        centerY + (bfm.getAscent() - bfm.getDescent()) / 2);

                // 单行加粗标题
                g.setColor(new Color(0x1F2937));
                g.setFont(titleFont);
                g.drawString(titles[i], textX, rowTop + 40);

                // 灰色副行：来源（标签）· 时间
                if (!subs[i].isEmpty()) {
                    g.setColor(new Color(0x8A94A6));
                    g.setFont(subFont);
                    g.drawString(subs[i], textX, rowTop + 70);
                }

                // 行间分隔线
                if (i < items.size() - 1) {
                    g.setColor(new Color(0xF1F5F9));
                    g.setStroke(new BasicStroke(1f));
                    g.drawLine(40, rowTop + rowHeight - 2, CARD_WIDTH - 40, rowTop + rowHeight - 2);
                }
                y += rowHeight;
            }
        } finally {
            g.dispose();
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (Exception e) {
            log.warn("资讯整卡图渲染失败，本次跳过: {}", e.getMessage());
            return null;
        }
    }

    /** 灰色副行文本：来源（标签）· 时间（缺项自动省略） */
    private String subtitle(NewsDigestService.DigestItem it) {
        StringBuilder sb = new StringBuilder();
        String src = safe(it.source());
        String tag = safe(it.tag());
        String time = safe(it.timeText());
        if (!src.isEmpty()) {
            sb.append(src);
        }
        if (!tag.isEmpty()) {
            sb.append(sb.length() > 0 ? "（" + tag + "）" : tag);
        }
        if (!time.isEmpty()) {
            sb.append(sb.length() > 0 ? " · " + time : time);
        }
        return sb.toString();
    }

    /** 单行省略：文本超过 maxWidth 时按像素截断并追加「…」 */
    private String ellipsize(FontMetrics fm, String text, int maxWidth) {
        if (text == null || text.isEmpty() || fm.stringWidth(text) <= maxWidth) {
            return text == null ? "" : text;
        }
        String ell = "…";
        int ellW = fm.stringWidth(ell);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (fm.stringWidth(sb.toString() + text.charAt(i)) + ellW > maxWidth) {
                break;
            }
            sb.append(text.charAt(i));
        }
        return sb.append(ell).toString();
    }

    /** 绘制整卡图顶部头图（浅蓝渐变 + 右侧实景 + ⚡ 储能资讯平台 + 每日精选 + 日期行） */
    private void paintCardHeader(Graphics2D g) {
        g.setPaint(new GradientPaint(0, 0, new Color(0xE4F0FE), CARD_WIDTH, 0, new Color(0xFFFFFF)));
        g.fillRect(0, 0, CARD_WIDTH, CARD_HEADER_H);
        if (PHOTO != null) {
            int dx = 340;
            int dw = CARD_WIDTH - dx;
            double targetAspect = dw / (double) CARD_HEADER_H;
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
            g.drawImage(PHOTO, dx, 0, dx + dw, CARD_HEADER_H, sx, sy, sx + sw, sy + sh, null);
            g.setPaint(new GradientPaint(dx, 0, new Color(0xF0F7FF), dx + 130, 0,
                    new Color(255, 255, 255, 0)));
            g.fillRect(dx, 0, 130, CARD_HEADER_H);
        }
        paintBolt(g, 46, 64, 30, 40, new Color(0x2FB463));
        g.setColor(new Color(0x1E9B58));
        g.setFont(font(Font.BOLD, 30));
        g.drawString("储能资讯平台", 98, 98);
        g.setColor(new Color(0x1B2A4A));
        g.setFont(font(Font.BOLD, 68));
        g.drawString("每日精选", 46, 226);
        g.setColor(new Color(0x64748B));
        g.setFont(font(Font.PLAIN, 26));
        g.drawString(dateLine(), 48, 276);
    }

    /** 按像素宽度贪心换行（中文按字、英文数字按字，够用即可） */
    private String[] wrap(Graphics2D g, String text, Font f, int maxWidth) {
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (fm.stringWidth(line.toString() + ch) > maxWidth && line.length() > 0) {
                lines.add(line.toString());
                line.setLength(0);
            }
            line.append(ch);
        }
        if (line.length() > 0) {
            lines.add(line.toString());
        }
        return lines.toArray(new String[0]);
    }

    /** 清理换行/回车（渲染前统一为单行文本） */
    private String safe(String text) {
        return text == null ? "" : text.replace("\n", " ").replace("\r", " ").trim();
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
