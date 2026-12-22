"""使用百炼北京地域的Qwen3.5-OCR验证车票照片。"""

import base64
import json
import sys
import time
import tkinter as tk
from pathlib import Path
from tkinter import simpledialog
from urllib.error import HTTPError
from urllib.request import Request, urlopen


def main():
    image = Path(sys.argv[1])
    data = base64.b64encode(image.read_bytes()).decode("ascii")
    # 密钥只在当前进程中使用
    root = tk.Tk()
    root.withdraw()
    root.attributes("-topmost", True)
    key = simpledialog.askstring(
        "车票识别 · qwen3.5-ocr",
        f"将原图 {image.name} 发送至阿里云百炼（北京）。\n请输入 API Key，取消则不上传。",
        show="*", parent=root,
    )
    root.destroy()
    if not key or not key.strip():
        sys.exit("已取消")

    prompt = (
        "仅提取车票票面明确印出的信息，输出一个JSON对象，缺失填null。"
        "字段为票号、出发站、到达站、车次、发车日期、发车时间、到达时间、"
        "车厢、座位号、席别、票价、检票信息、优惠标记、票据用途、底部编码、车票链接。"
        "保留前导零。链接只填明文网址，不猜测二维码内容。不要输出姓名和证件号。"
    )
    content = [
        {"type": "image_url", "image_url": {"url": "data:image/jpeg;base64," + data}},
        {"type": "text", "text": prompt},
    ]
    payload = {"model": "qwen3.5-ocr", "messages": [{"role": "user", "content": content}]}
    request = Request(
        "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions",
        data=json.dumps(payload).encode(),
        headers={"Authorization": "Bearer " + key.strip(), "Content-Type": "application/json"},
    )
    start = time.monotonic()
    try:
        with urlopen(request, timeout=90) as response:
            result = json.load(response)
    except HTTPError as error:
        sys.exit(f"百炼请求失败 HTTP {error.code}")
    except (OSError, ValueError) as error:
        sys.exit(type(error).__name__)
    # 模型有时会包裹Markdown代码块，或把缺失值写成字符串
    text = result["choices"][0]["message"]["content"].strip()
    fields = json.loads(text.removeprefix("```json").removesuffix("```").strip())
    for name, value in fields.items():
        if value in ("null", ""):
            fields[name] = None
    print(json.dumps(fields, ensure_ascii=False, indent=2))
    print(f"耗时 {time.monotonic() - start:.2f}s", result.get("usage"))


if __name__ == "__main__":
    main()
