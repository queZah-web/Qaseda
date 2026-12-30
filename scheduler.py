"""جدولة رسائل في مجموعاتك على التليجرام، من حسابك الشخصي.

يستخدم ميزة "الرسائل المجدولة" الأصلية في التليجرام: بعد الجدولة
يتولى التليجرام الإرسال، فلا حاجة لبقاء البرنامج شغالاً.
"""

import asyncio
import json
import os
from datetime import datetime, timedelta, timezone
from getpass import getpass
from pathlib import Path

from telethon import TelegramClient, errors, functions

BASE = Path(__file__).resolve().parent
CONFIG = BASE / "config.json"
SESSION = BASE / "account"

MIN_MINUTES = 1
MAX_MINUTES = 60
MAX_SCHEDULED = 100  # حد التليجرام للرسائل المجدولة في كل محادثة


def build_plan(messages, minutes, repeats, now):
    """يرجع قائمة (الوقت، الرسالة)، وبين كل رسالة والتي بعدها `minutes` دقيقة."""
    if not MIN_MINUTES <= minutes <= MAX_MINUTES:
        raise ValueError("الفاصل لازم يكون من 1 إلى 60 دقيقة")
    return [
        (now + timedelta(minutes=minutes * (i + 1)), text)
        for i, text in enumerate(messages * repeats)
    ]


def ask_int(prompt, low, high):
    while True:
        try:
            value = int(input(f"{prompt} ({low}-{high}): ").strip())
        except ValueError:
            value = None
        if value is not None and low <= value <= high:
            return value
        print(f"اكتب رقم من {low} إلى {high}.")


def load_config():
    if CONFIG.exists():
        return json.loads(CONFIG.read_text())
    print("أول مرة: جيب api_id و api_hash من https://my.telegram.org")
    config = {
        "api_id": ask_int("api_id", 1, 2**31 - 1),
        "api_hash": getpass("api_hash (ما يظهر وأنت تكتب): ").strip(),
    }
    fd = os.open(CONFIG, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w") as f:
        json.dump(config, f)
    return config


def can_write(entity):
    if getattr(entity, "creator", False) or getattr(entity, "admin_rights", None):
        return True
    if getattr(entity, "left", False):
        return False
    return not any(
        getattr(getattr(entity, name, None), "send_messages", False)
        for name in ("banned_rights", "default_banned_rights")
    )


async def my_groups(client):
    """المجموعات التي تقدر تكتب فيها، سواء كنت مشرفاً أو عضواً."""
    groups = []
    async for dialog in client.iter_dialogs():
        e = dialog.entity
        if not dialog.is_group or getattr(e, "migrated_to", None):
            continue
        if can_write(e):
            groups.append(dialog)
    return groups


async def get_scheduled(client, group):
    result = await client(
        functions.messages.GetScheduledHistoryRequest(peer=group, hash=0)
    )
    return sorted(result.messages, key=lambda m: m.date)


async def schedule_plan(client, group, plan):
    for done, (when, text) in enumerate(plan, 1):
        # parse_mode=None حتى تبقى الأوامر كما هي (مثل /my_command_)
        await client.send_message(group, text, schedule=when, parse_mode=None)
        print(f"\rتمت جدولة {done}/{len(plan)}", end="", flush=True)
        await asyncio.sleep(0.5)
    print()


async def add(client, group):
    free = MAX_SCHEDULED - len(await get_scheduled(client, group))
    if free <= 0:
        print("وصلت حد التليجرام (100 رسالة مجدولة). انتظر أو احذف القديمة.")
        return

    print("اكتب الأوامر، كل أمر بسطر. اضغط Enter على سطر فارغ للإنهاء:")
    messages = []
    while line := input("> ").strip():
        messages.append(line)
    if not messages:
        return
    if len(messages) > free:
        print(f"المتاح حالياً {free} رسالة فقط.")
        return

    minutes = ask_int("كم دقيقة بين رسالة ورسالة؟", MIN_MINUTES, MAX_MINUTES)
    repeats = ask_int("كم مرة تتكرر القائمة؟", 1, free // len(messages))
    plan = build_plan(messages, minutes, repeats, datetime.now(timezone.utc))

    print(f"\n{len(plan)} رسالة، الأولى {plan[0][0].astimezone():%m-%d %H:%M}"
          f" والأخيرة {plan[-1][0].astimezone():%m-%d %H:%M}")
    if ask_int("1 = جدول، 0 = إلغاء", 0, 1):
        # نحسب الأوقات من جديد لأن التأكيد ممكن يتأخر
        plan = build_plan(messages, minutes, repeats, datetime.now(timezone.utc))
        await schedule_plan(client, group, plan)


async def show(client, group):
    scheduled = await get_scheduled(client, group)
    if not scheduled:
        print("ماكو رسائل مجدولة.")
    for m in scheduled:
        print(f"{m.date.astimezone():%m-%d %H:%M}  {m.message or '[وسائط]'}")
    return scheduled


async def clear(client, group):
    scheduled = await show(client, group)
    if scheduled and ask_int("تحذف كل هذه الرسائل؟ 1 = نعم، 0 = لا", 0, 1):
        await client(functions.messages.DeleteScheduledMessagesRequest(
            peer=group, id=[m.id for m in scheduled]))
        print("تم الحذف.")


async def main():
    config = load_config()
    client = TelegramClient(str(SESSION), config["api_id"], config["api_hash"])
    await client.start(
        phone=lambda: input("رقم هاتفك مع رمز الدولة (مثل +964...): "),
        code_callback=lambda: input("الكود اللي وصلك بالتليجرام: "),
        password=lambda: getpass("كلمة سر التحقق بخطوتين: "),
    )
    try:
        groups = await my_groups(client)
        if not groups:
            print("ما لقيت مجموعة تكدر تكتب بيها.")
            return
        for i, g in enumerate(groups, 1):
            print(f"{i}. {g.name}")
        group = groups[ask_int("اختر المجموعة", 1, len(groups)) - 1].input_entity

        actions = {1: add, 2: show, 3: clear}
        while True:
            print("\n1. جدولة رسائل\n2. عرض المجدولة\n3. حذف المجدولة\n0. خروج")
            choice = ask_int("اختيارك", 0, 3)
            if choice == 0:
                return
            try:
                await actions[choice](client, group)
            except errors.FloodWaitError as e:
                print(f"\nالتليجرام طلب الانتظار {e.seconds} ثانية. "
                      "اختر 2 حتى تشوف اللي انجدول قبل ما تعيد.")
            except errors.RPCError as e:
                print(f"\nرفض التليجرام الطلب: {e}")
    finally:
        await client.disconnect()


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except (KeyboardInterrupt, EOFError):
        print("\nمع السلامة")
