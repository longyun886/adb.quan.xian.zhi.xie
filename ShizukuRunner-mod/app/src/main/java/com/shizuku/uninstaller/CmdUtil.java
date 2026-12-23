package com.shizuku.uninstaller;

/**
 * [m1 增强] 命令工具：自动去前缀 + 执行结果中文提示
 * 对应 光实验室.md 需求 ⑥-2 (自动去前缀 adb shell) 与 ⑥-4 (执行结果支持中文提示)
 */
public class CmdUtil {

    /**
     * 自动去前缀：把从网页/聊天里复制来的整段 adb 命令裁成设备端可直接执行的形式。
     * 处理：
     *   "adb shell xxx"            -> "xxx"
     *   "adb -s <serial> shell xxx" -> "xxx"
     *   "adb -s <serial> xxx"       -> "xxx"
     *   "adb xxx"                   -> "xxx"
     *   "su -c 'xxx'" / "su -c xxx" -> "xxx" (去掉外层引号)
     *   首尾成对引号                -> 去引号
     */
    public static String strip(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty()) return t;

        // 循环剥壳，直到不再变化（防止多重包裹）
        for (int i = 0; i < 8; i++) {
            String next = t;

            // 成对外层引号
            if (next.length() >= 2
                    && ((next.startsWith("\"") && next.endsWith("\""))
                    || (next.startsWith("'") && next.endsWith("'")))) {
                String inner = next.substring(1, next.length() - 1).trim();
                // 只有当内部不再像"引号包裹的整条命令"时才去掉外层引号，
                // 避免 "echo "a b"" 这种被误剥
                next = inner;
            }

            String low = next.toLowerCase();
            if (low.startsWith("adb ") || low.equals("adb")) {
                String rest = next.substring(3).trim();
                String lowRest = rest.toLowerCase();
                // adb -s <serial> shell xxx / adb -s <serial> xxx
                if (lowRest.startsWith("-s ")) {
                    int sp = rest.indexOf(' ', 3);
                    if (sp > 0) {
                        rest = rest.substring(sp + 1).trim();
                        lowRest = rest.toLowerCase();
                    }
                }
                // adb shell xxx
                if (lowRest.startsWith("shell ")) {
                    rest = rest.substring(6).trim();
                } else if (lowRest.equals("shell")) {
                    rest = "";
                }
                next = rest;
            } else if (low.startsWith("su -c ") ) {
                next = next.substring(6).trim();
            }
            if (next.equals(t)) break;
            t = next;
            if (t.isEmpty()) break;
        }
        return t;
    }

    /**
     * 由返回值 + 输出特征，推断一句中文提示。
     *
     * @param exit 返回值
     * @param out  正常输出的末尾片段（用于特征匹配）
     * @param err  报错输出的末尾片段
     * @return 中文提示（不带颜色，调用方自行上色）
     */
    public static String zhHint(int exit, String out, String err) {
        if (exit == 0) return "执行成功";

        String all = ((err == null ? "" : err) + "\n" + (out == null ? "" : out)).toLowerCase();

        if (exit == 127) return "执行失败：命令不存在(127)，检查命令名拼写";
        if (exit == 126) return "执行失败：无执行权限或不是可执行文件(126)";

        if (all.contains("unknown package") || all.contains("unknown command: pm")
                || all.contains("package unknown") || all.contains("doesn't exist")
                || all.contains("not installed")) {
            return "执行失败：应用未安装或包名有误";
        }
        if (all.contains("permission denial") || all.contains("securityexception")) {
            return "执行失败：权限被拒绝——该 ROM 可能不接受此 AppOp 写入（见光实验室④）";
        }
        if (all.contains("operation not allowed") || all.contains("not allowed")
                || all.contains("operation not permitted")) {
            return "执行失败：系统拒绝此操作（部分 ROM 限制 shell 写入）";
        }
        if (all.contains("read-only file system")) {
            return "执行失败：目标在只读文件系统上";
        }
        if (all.contains("syntax error")) {
            return "执行失败：命令语法错误";
        }
        if (all.contains("not found") || all.contains("no such file")) {
            return "执行失败：找不到命令或文件";
        }
        if (all.contains("usage:") || all.contains("bad argument") || all.contains("bad option")) {
            return "执行失败：参数用法不对，对照命令的 usage 提示";
        }
        if (all.contains("invalid") || all.contains("illegal")) {
            return "执行失败：参数非法";
        }
        if (all.contains("timeout") || all.contains("timed out")) {
            return "执行失败：执行超时";
        }
        return "执行失败(返回值 " + exit + ")，详见上方红色报错";
    }
}
