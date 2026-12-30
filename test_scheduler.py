import unittest
from datetime import datetime, timedelta, timezone
from types import SimpleNamespace as NS
from unittest.mock import patch

import scheduler as s

NOW = datetime(2026, 1, 1, tzinfo=timezone.utc)


class FakeClient:
    def __init__(self, existing=0):
        self.items = [NS(id=i, date=NOW, message="old") for i in range(existing)]

    async def send_message(self, group, text, schedule, parse_mode):
        assert parse_mode is None
        self.items.append(NS(id=len(self.items), date=schedule, message=text))

    async def __call__(self, request):
        if isinstance(request, s.functions.messages.DeleteScheduledMessagesRequest):
            self.items = [m for m in self.items if m.id not in request.id]
        return NS(messages=list(self.items))


async def no_sleep(_):
    pass


class Tests(unittest.IsolatedAsyncioTestCase):
    def test_plan_spacing_and_order(self):
        plan = s.build_plan(["/a", "/b"], 7, 2, NOW)
        self.assertEqual([t for _, t in plan], ["/a", "/b", "/a", "/b"])
        self.assertEqual([w - NOW for w, _ in plan],
                         [timedelta(minutes=m) for m in (7, 14, 21, 28)])

    def test_interval_limits(self):
        for ok in (1, 60):
            s.build_plan(["/a"], ok, 1, NOW)
        for bad in (0, 61):
            with self.assertRaises(ValueError):
                s.build_plan(["/a"], bad, 1, NOW)

    def test_can_write(self):
        muted = NS(send_messages=True)
        self.assertTrue(s.can_write(NS()))
        self.assertTrue(s.can_write(NS(creator=True, default_banned_rights=muted)))
        self.assertFalse(s.can_write(NS(left=True)))
        self.assertFalse(s.can_write(NS(banned_rights=muted)))
        self.assertFalse(s.can_write(NS(default_banned_rights=muted)))

    async def test_add_then_clear(self):
        client = FakeClient()
        # 61 مرفوض ثم 5 مقبول
        answers = ["/a_b_", "/c", "", "61", "5", "3", "1"]
        with patch("builtins.input", side_effect=answers), \
                patch.object(s.asyncio, "sleep", no_sleep):
            await s.add(client, "g")
        self.assertEqual([m.message for m in client.items], ["/a_b_", "/c"] * 3)
        with patch("builtins.input", side_effect=["1"]):
            await s.clear(client, "g")
        self.assertEqual(client.items, [])

    async def test_full_queue_adds_nothing(self):
        client = FakeClient(existing=100)
        await s.add(client, "g")
        self.assertEqual(len(client.items), 100)


if __name__ == "__main__":
    unittest.main()
