import unittest
from tools.e2e_validation.perf_phone import Phone, front_package, start_time, synthetic_chat, total_pss


class PerfPhoneTest(unittest.TestCase):
    def test_refuses_every_package_that_is_not_the_test_build(self):
        for name in ('dev.androidagent.app', 'dev.androidagent.app.dev', 'dev.androidagent.app.dev.v1', 'dev.androidagent.app.v1;id', 'com.whatsapp'):
            with self.assertRaises(SystemExit): Phone('serial', name)
        Phone('serial', 'dev.androidagent.app.v1')

    def test_chat_ids_match_javas_name_uuid(self):
        # UUID.nameUUIDFromBytes("qa-chat-0"): version 3, IETF variant, stable.
        chat = synthetic_chat(0)
        self.assertEqual((chat[14], chat[19] in '89ab', len(chat)), ('3', True, 36))
        self.assertEqual(chat, synthetic_chat(0))
        self.assertNotEqual(chat, synthetic_chat(1))

    def test_reads_only_a_finished_start(self):
        self.assertEqual(start_time('Status: ok\nLaunchState: COLD\nTotalTime: 812\nWaitTime: 815\n'), 812)
        self.assertIsNone(start_time('Status: timeout\nTotalTime: 812\n'))
        self.assertIsNone(start_time('Error: Activity class does not exist.'))

    def test_reads_user_and_package_in_front(self):
        line = '    topResumedActivity=ActivityRecord{abc1 u0 dev.androidagent.app.v1/dev.androidagent.app.MainActivity t12}'
        self.assertEqual(front_package(line), (0, 'dev.androidagent.app.v1'))
        self.assertIsNone(front_package(''))

    def test_reads_total_pss(self):
        self.assertEqual(total_pss('  TOTAL PSS:   212345   TOTAL RSS: 300000'), 212345)
        self.assertIsNone(total_pss('No process found'))


if __name__ == '__main__': unittest.main()
