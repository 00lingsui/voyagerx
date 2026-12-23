"""发布前处理：把扩展包 base64 注入 index.html 占位符。
用法：python prepare_deploy.py
"""
import base64
import pathlib
import shutil

BASE = pathlib.Path(__file__).parent
APP = BASE / 'app'
ZIP_SRC = BASE / 'voyagerx-extension.zip'
TARGET = APP / 'index.html'
PLACEHOLDER = '__EXT_B64__'


def main():
    if not ZIP_SRC.exists():
        raise SystemExit(f'找不到扩展包：{ZIP_SRC}')
    b64 = base64.b64encode(ZIP_SRC.read_bytes()).decode('ascii')
    html = TARGET.read_text(encoding='utf-8')
    if PLACEHOLDER not in html:
        # 已注入过，替换掉旧内容
        import re
        html = re.sub(r"var EXT_B64 = '[^']*';", "var EXT_B64 = '" + b64 + "';", html)
    else:
        html = html.replace(PLACEHOLDER, b64)
    TARGET.write_text(html, encoding='utf-8')

    # 同步最新版本的油猴脚本与扩展包到 app/ 目录
    for name in ('voyagerx.user.js', 'voyagerx-extension.zip'):
        src = BASE / name
        if src.exists():
            shutil.copy2(src, APP / name)

    print(f'已注入 base64（{len(b64):,} 字符）')
    print(f'index.html 大小：{TARGET.stat().st_size:,} 字节')
    print('app/ 目录：')
    for f in sorted(APP.iterdir()):
        print(f'  {f.name:<28} {f.stat().st_size:>9,} 字节')


if __name__ == '__main__':
    main()
