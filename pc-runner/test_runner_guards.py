import os
import sys
import tempfile
import time
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import victorbots_runner as vr


class SafeJoin(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = os.path.realpath(self.tmp.name)
        os.makedirs(os.path.join(self.root, "sub"))
        self.outside = tempfile.TemporaryDirectory()
        self.addCleanup(self.outside.cleanup)

    def test_empty_and_none_resolve_to_the_root(self):
        self.assertEqual(vr.safe_join(self.root, None), self.root)
        self.assertEqual(vr.safe_join(self.root, ""), self.root)
        self.assertEqual(vr.safe_join(self.root, "."), self.root)

    def test_relative_paths_stay_inside(self):
        self.assertEqual(vr.safe_join(self.root, "sub"), os.path.join(self.root, "sub"))
        self.assertEqual(vr.safe_join(self.root, "sub/../sub/x.txt"), os.path.join(self.root, "sub", "x.txt"))

    def test_traversal_absolute_and_nul_are_refused(self):
        for bad in ("..", "../x", "sub/../../x", "/etc/passwd", "a\x00b"):
            with self.subTest(rel=bad), self.assertRaises(ValueError):
                vr.safe_join(self.root, bad)

    def test_sibling_directory_with_the_same_prefix_is_not_inside(self):
        sibling = self.root + "-evil"
        os.makedirs(sibling)
        self.addCleanup(os.rmdir, sibling)
        with self.assertRaises(ValueError):
            vr.safe_join(self.root, "../" + os.path.basename(sibling))

    def test_symlink_escape_is_refused(self):
        os.symlink(self.outside.name, os.path.join(self.root, "link"))
        with self.assertRaises(ValueError):
            vr.safe_join(self.root, "link")
        with self.assertRaises(ValueError):
            vr.safe_join(self.root, "link/file.txt")

    def test_symlink_that_stays_inside_is_allowed(self):
        os.symlink(os.path.join(self.root, "sub"), os.path.join(self.root, "alias"))
        self.assertEqual(vr.safe_join(self.root, "alias"), os.path.join(self.root, "sub"))


class SecretPaths(unittest.TestCase):
    def test_secret_file_names_are_detected_case_insensitively(self):
        for p in ("/w/.env", "/w/.env.production", "/w/key.PEM", "/w/a/id_rsa", "/w/id_ed25519", "/w/store.jks",
                  "/w/Credentials.json", "/w/secrets.yml", "/w/.netrc", "/w/.npmrc", "/w/local.properties", "/w/db.kdbx"):
            with self.subTest(path=p):
                self.assertTrue(vr.is_secret_path(p))

    def test_ssh_and_gnupg_directories_are_secret_whatever_the_file(self):
        self.assertTrue(vr.is_secret_path("/home/u/.ssh/config"))
        self.assertTrue(vr.is_secret_path("/home/u/.gnupg/pubring.kbx"))

    def test_ordinary_files_are_not_secret(self):
        for p in ("/w/README.md", "/w/src/main.py", "/w/environment.md", "/w/id_rsa.pub.txt", "/w/keys.txt"):
            with self.subTest(path=p):
                self.assertFalse(vr.is_secret_path(p))


class Redact(unittest.TestCase):
    def test_authorization_headers_and_bearer_tokens(self):
        self.assertEqual(vr.redact("Authorization: Bearer abcdef123456"), "Authorization: Bearer [redacted]")
        self.assertNotIn("abcdef123456", vr.redact("curl -H 'authorization: basic dXNlcjpwYXNz'"))
        self.assertNotIn("abc.def-123", vr.redact("sent bearer abc.def-123 to server"))

    def test_secret_key_variable_names(self):
        for name in ("AWS_SECRET_ACCESS_KEY", "SECRET_KEY", "SECRET_KEY_BASE", "secretAccessKey"):
            with self.subTest(name=name):
                self.assertEqual(vr.redact(name + "=fixture1234abcd"), name + "=[redacted]")
                self.assertEqual(vr.redact('{"%s": "fixture1234abcd"}' % name), '{"%s": "[redacted]"}' % name)
                escaped = r'{\"%s\": \"%s\"}'
                self.assertEqual(vr.redact(escaped % (name, "fixture1234abcd")), escaped % (name, "[redacted]"))
        self.assertEqual(vr.redact("secret_key_file=/etc/x"), "secret_key_file=/etc/x")

    def test_versioned_secret_key_names(self):
        for name in ("TOKEN_SECRET_V2", "API_KEY_2", "password2", "SECRET_KEY_V3"):
            with self.subTest(name=name):
                self.assertEqual(vr.redact(name + "=fixture1234abcd"), name + "=[redacted]")
                self.assertEqual(vr.redact('{"%s": "fixture1234abcd"}' % name), '{"%s": "[redacted]"}' % name)
                self.assertEqual(vr.redact('{"%s": fixture1234abcd}' % name), '{"%s": [redacted]}' % name)
                escaped = r'{\"%s\": \"%s\"}'
                self.assertEqual(vr.redact(escaped % (name, "fixture1234abcd")), escaped % (name, "[redacted]"))
        self.assertEqual(vr.redact("token_count=12345"), "token_count=12345")
        self.assertEqual(vr.redact('{"tokens_v2": 5000}'), '{"tokens_v2": 5000}')

    def test_environment_word_after_a_secret_name(self):
        for name in ("API_KEY_PROD", "DB_PASSWORD_STAGING", "SECRET_KEY_PRODUCTION", "token_test", "SECRET_DEV", "password_v2_old"):
            with self.subTest(name=name):
                self.assertEqual(vr.redact(name + "=fixture1234abcd"), name + "=[redacted]")
                self.assertEqual(vr.redact('{"%s": "fixture1234abcd"}' % name), '{"%s": "[redacted]"}' % name)
                self.assertEqual(vr.redact('{"%s": fixture1234abcd}' % name), '{"%s": [redacted]}' % name)
        self.assertEqual(vr.redact("token_count_prod=12345"), "token_count_prod=12345")
        self.assertEqual(vr.redact('{"tokens_prod": 5000}'), '{"tokens_prod": 5000}')

    def test_key_value_secrets(self):
        for text in ("api_key=hunter2hunter2", "TOKEN: abcd1234", "password = 'p4ssw0rd'", "passwd:xyz789", "secret=abcd"):
            with self.subTest(text=text):
                out = vr.redact(text)
                self.assertIn("[redacted]", out)
                self.assertNotIn("hunter2", out)
                self.assertNotIn("abcd1234", out)
                self.assertNotIn("p4ssw0rd", out)

    def test_quoted_and_json_style_secrets_are_redacted(self):
        for text in ("password = 'p4ssw0rd'", '{"token": "abcd1234"}', "api_key: \"hunter2hunter2\""):
            with self.subTest(text=text):
                out = vr.redact(text)
                self.assertIn("[redacted]", out)
                for leaked in ("p4ssw0rd", "abcd1234", "hunter2"):
                    self.assertNotIn(leaked, out)

    def test_full_quoted_values_and_partial_lines_are_redacted(self):
        for text in (
            "password='fixture-left fixture-right' safe-annotation",
            r'{"token":"fixture-left \"fixture-right\""} safe-annotation',
            "secret='fixture-left fixture-right\nsafe-annotation",
            "api_key='x' safe-annotation",
        ):
            with self.subTest(text=text):
                out = vr.redact(text)
                self.assertNotIn("fixture-left", out)
                self.assertNotIn("fixture-right", out)
                self.assertNotIn("'x'", out)
                self.assertIn("safe-annotation", out)
                self.assertIn("[redacted]", out)
                self.assertEqual(vr.redact(out), out)

    def test_short_values_below_four_characters_are_left_alone(self):
        self.assertEqual(vr.redact("token=abc"), "token=abc")

    def test_prefixed_provider_tokens(self):
        for tok in ("sk-abcdefgh12345", "ghp_ABCDEFGHijkl1234", "xoxb-1234567890ab"):
            with self.subTest(tok=tok):
                self.assertEqual(vr.redact("use " + tok + " now"), "use [redacted] now")

    def test_private_key_blocks_are_replaced_whole(self):
        pem = "x\n-----BEGIN RSA PRIVATE KEY-----\nMIIabc\ndef==\n-----END RSA PRIVATE KEY-----\ny"
        self.assertEqual(vr.redact(pem), "x\n[redacted private key]\ny")

    def test_json_nested_in_a_json_string_is_redacted(self):
        cases = {
            r'{\"token\": \"abcd1234\"}': r'{\"token\": \"[redacted]\"}',
            r'{"note": "{\"token\": \"abcd1234\"}"}': r'{"note": "{\"token\": \"[redacted]\"}"}',
            r'{\"token\": \"ab\\\"cd ef\"} tail': r'{\"token\": \"[redacted]\"} tail',
            r'{\"tokens\": \"5000\"}': r'{\"tokens\": \"5000\"}',
            r'{\"token\": \"\"}': r'{\"token\": \"\"}',
        }
        for text, want in cases.items():
            with self.subTest(text=text):
                out = vr.redact(text)
                self.assertEqual(out, want)
                self.assertEqual(vr.redact(out), out)

    def test_json_escaped_two_or_more_levels_deep_is_redacted(self):
        for bs in (3, 7, 15):
            q = "\\" * bs + '"'
            cases = {
                "{%spassword%s:%shunter2hunter2%s}" % (q, q, q, q): "{%spassword%s:%s[redacted]%s}" % (q, q, q, q),
                "{%stoken%s: %sab cd ef%s,\"n\": 1} tail" % (q, q, q, q): "{%stoken%s: %s[redacted]%s,\"n\": 1} tail" % (q, q, q, q),
                "{%spassword%s: hunter2hunter2}" % (q, q): "{%spassword%s: [redacted]}" % (q, q),
                "{%sapi_key%s: 12345678}" % (q, q): "{%sapi_key%s: [redacted]}" % (q, q),
                "{%spassword%s: true}" % (q, q): "{%spassword%s: true}" % (q, q),
                "{%stoken%s: null}" % (q, q): "{%stoken%s: null}" % (q, q),
                "{%spassword%s: abc}" % (q, q): "{%spassword%s: abc}" % (q, q),
                "{%spassword%s: 123}" % (q, q): "{%spassword%s: 123}" % (q, q),
                "{%sname%s:%shunter2hunter2%s}" % (q, q, q, q): "{%sname%s:%shunter2hunter2%s}" % (q, q, q, q),
                "{%stokens%s:%s5000%s}" % (q, q, q, q): "{%stokens%s:%s5000%s}" % (q, q, q, q),
                "{%stoken%s:%s%s}" % (q, q, q, q): "{%stoken%s:%s%s}" % (q, q, q, q),
                "{%stoken%s: %sleaky words\nnext" % (q, q, q): "{%stoken%s: %s[redacted]\nnext" % (q, q, q),
            }
            for text, want in cases.items():
                with self.subTest(backslashes=bs, text=text):
                    out = vr.redact(text)
                    self.assertEqual(out, want)
                    self.assertEqual(vr.redact(out), out)
        q1, q3, q7 = "\\" + '"', "\\" * 3 + '"', "\\" * 7 + '"'
        cases = {
            # a deeper escaped quote inside the value does not end it
            "{%stoken%s: %sab%scd ef%s} tail" % (q3, q3, q3, q7, q3): "{%stoken%s: %s[redacted]%s} tail" % (q3, q3, q3, q3),
            # level-2 JSON inside a level-1 string inside a plain string
            '{"a": "{%sb%s: %s{%spassword%s: %sabcd1234%s}%s}"}' % (q1, q1, q1, q3, q3, q3, q3, q1):
                '{"a": "{%sb%s: %s{%spassword%s: %s[redacted]%s}%s}"}' % (q1, q1, q1, q3, q3, q3, q3, q1),
            # a shallower escape ends a deep value and stays
            "{%sx%s: %s{%stoken%s: %sabcd1234%s}" % (q1, q1, q1, q3, q3, q3, q1): "{%sx%s: %s{%stoken%s: %s[redacted]%s}" % (q1, q1, q1, q3, q3, q3, q1),
            # level 1 is unchanged
            "{%stoken%s: %sabcd1234%s}" % (q1, q1, q1, q1): "{%stoken%s: %s[redacted]%s}" % (q1, q1, q1, q1),
        }
        for text, want in cases.items():
            with self.subTest(text=text):
                out = vr.redact(text)
                self.assertEqual(out, want)
                self.assertEqual(vr.redact(out), out)

    def test_unquoted_password_true_is_still_redacted(self):
        self.assertEqual(vr.redact("password: true"), "password=[redacted]")

    def test_deep_escaped_json_on_millions_of_characters_is_fast(self):
        q3, q7 = "\\" * 3 + '"', "\\" * 7 + '"'
        pair = "{%spassword%s: %shunter2hunter2%s,%sx%s: 1} " % (q3, q3, q3, q3, q7, q7)
        inputs = {
            "pairs": (pair * (3000000 // len(pair) + 1), lambda out, text: "hunter2" not in out),
            "unterminated value": ("{%stoken%s: %s" % (q3, q3, q3) + "a b" * 1333334,
                                   lambda out, text: out == "{%stoken%s: %s[redacted]" % (q3, q3, q3)),
            "backslashes after a key": ('{"password": ' + "\\" * 3000000 + "zz", lambda out, text: out.startswith('{"password": ')),
            "deep keys without a value": (("password" + q3 + " ") * 200000, lambda out, text: out == text),
            "backslashes inside a key quote": ('{"password' + "\\" * 2000000 + '": hunter2hunter2}',
                                              lambda out, text: out.endswith("[redacted]}") and "hunter2" not in out),
        }
        for name, (text, ok) in inputs.items():
            with self.subTest(name):
                t0 = time.monotonic()
                out = vr.redact(text)
                elapsed = time.monotonic() - t0
                self.assertTrue(ok(out, text), name)
                self.assertLess(elapsed, 3.0, "redact took %.1fs on %d characters (%s)" % (elapsed, len(text), name))

    def test_json_with_escaped_single_quotes_is_redacted(self):
        for bs in (1, 3, 7, 15):
            q = "\\" * bs + "'"
            cases = {
                "{%spassword%s:%shunter2hunter2%s}" % (q, q, q, q): "{%spassword%s:%s[redacted]%s}" % (q, q, q, q),
                "{%sapi_key%s: %ssk-abc%s}" % (q, q, q, q): "{%sapi_key%s: %s[redacted]%s}" % (q, q, q, q),
                "{%stoken%s: %sab cd ef%s,'n': 1} tail" % (q, q, q, q): "{%stoken%s: %s[redacted]%s,'n': 1} tail" % (q, q, q, q),
                "{'password': %shunter2hunter2%s}" % (q, q): "{'password': %s[redacted]%s}" % (q, q),
                "{%spassword%s: hunter2hunter2}" % (q, q): "{%spassword%s: [redacted]}" % (q, q),
                "{%sapi_key%s: 12345678}" % (q, q): "{%sapi_key%s: [redacted]}" % (q, q),
                "{%spassword%s: true}" % (q, q): "{%spassword%s: true}" % (q, q),
                "{%spassword%s: \\\\}" % (q, q): "{%spassword%s: \\\\}" % (q, q),
                "{%sname%s:%shunter2hunter2%s}" % (q, q, q, q): "{%sname%s:%shunter2hunter2%s}" % (q, q, q, q),
                "{%stoken_count%s:%s5000%s}" % (q, q, q, q): "{%stoken_count%s:%s5000%s}" % (q, q, q, q),
                "{%stoken%s:%s%s}" % (q, q, q, q): "{%stoken%s:%s%s}" % (q, q, q, q),
                "{%stoken%s: %sleaky words\nnext" % (q, q, q): "{%stoken%s: %s[redacted]\nnext" % (q, q, q),
            }
            for text, want in cases.items():
                with self.subTest(backslashes=bs, text=text):
                    out = vr.redact(text)
                    self.assertEqual(out, want)
                    self.assertEqual(vr.redact(out), out)
        s1, s3, s7 = "\\" + "'", "\\" * 3 + "'", "\\" * 7 + "'"
        q1 = "\\" + '"'
        cases = {
            "{'password': \\'hunter2hunter2\\'}": "{'password': \\'[redacted]\\'}",
            '{"password": %shunter2hunter2%s}' % (q1, q1): '{"password": %s[redacted]%s}' % (q1, q1),
            '{"note": "{%stoken%s: %sabcd1234%s}"}' % (s1, s1, s1, s1): '{"note": "{%stoken%s: %s[redacted]%s}"}' % (s1, s1, s1, s1),
            "{%stoken%s: %sab%scd ef%s} tail" % (s3, s3, s3, s7, s3): "{%stoken%s: %s[redacted]%s} tail" % (s3, s3, s3, s3),
            "{%sx%s: %s{%stoken%s: %sabcd1234%s}" % (s1, s1, s1, s3, s3, s3, s1): "{%sx%s: %s{%stoken%s: %s[redacted]%s}" % (s1, s1, s1, s3, s3, s3, s1),
            "{%spassword%s:%shunter2hunter2%s,%stoken%s:%sabcd1234%s}" % (s3, s3, s3, s3, s3, s3, s3, s3):
                "{%spassword%s:%s[redacted]%s,%stoken%s:%s[redacted]%s}" % (s3, s3, s3, s3, s3, s3, s3, s3),
            '{%stoken%s: %sit\'s secret%s}' % (q1, q1, q1, q1): '{%stoken%s: %s[redacted]%s}' % (q1, q1, q1, q1),
            "don\\'t panic, it\\'s fine: \\'ok\\'": "don\\'t panic, it\\'s fine: \\'ok\\'",
            "{\\'name\\': \\'hunter2hunter2\\'}": "{\\'name\\': \\'hunter2hunter2\\'}",
            "{\\'password\\': true}": "{\\'password\\': true}",
        }
        for text, want in cases.items():
            with self.subTest(text=text):
                out = vr.redact(text)
                self.assertEqual(out, want)
                self.assertEqual(vr.redact(out), out)

    def test_escaped_single_quote_json_on_millions_of_characters_is_fast(self):
        s3, s7 = "\\" * 3 + "'", "\\" * 7 + "'"
        pair = "{%spassword%s: %shunter2hunter2%s,%sx%s: 1} " % (s3, s3, s3, s3, s7, s7)
        inputs = {
            "pairs": (pair * (3000000 // len(pair) + 1), lambda out, text: "hunter2" not in out),
            "unterminated value": ("{%stoken%s: %s" % (s3, s3, s3) + "a b" * 1333334,
                                   lambda out, text: out == "{%stoken%s: %s[redacted]" % (s3, s3, s3)),
            "backslashes after a key": ("{'password': " + "\\" * 3000000 + "zz", lambda out, text: out.startswith("{'password': ")),
            "keys without a value": (("password" + s3 + " ") * 200000, lambda out, text: out == text),
            "backslashes inside a key quote": ("{'password" + "\\" * 2000000 + "': hunter2hunter2}",
                                              lambda out, text: out.endswith("[redacted]}") and "hunter2" not in out),
        }
        for name, (text, ok) in inputs.items():
            with self.subTest(name):
                t0 = time.monotonic()
                out = vr.redact(text)
                elapsed = time.monotonic() - t0
                self.assertTrue(ok(out, text), name)
                self.assertLess(elapsed, 3.0, "redact took %.1fs on %d characters (%s)" % (elapsed, len(text), name))

    def test_plain_text_is_unchanged_and_redaction_is_idempotent(self):
        plain = "built 3 files in 2s; tokens used: many"
        self.assertEqual(vr.redact(plain), plain)
        once = vr.redact("api_key=hunter2hunter2 and sk-abcdefgh12345")
        self.assertEqual(vr.redact(once), once)

    def test_numeric_secrets_after_a_quoted_key_keep_the_punctuation(self):
        cases = {
            '{"password": 12345678}': '{"password": [redacted]}',
            '{"token":12345678,"x":1}': '{"token":[redacted],"x":1}',
            '{"password": -12.5e3, "a": 1}': '{"password": [redacted], "a": 1}',
            r'{\"password\": 12345678}': r'{\"password\": [redacted]}',
            r'{\"token\": 123456, \"a\": 1}': r'{\"token\": [redacted], \"a\": 1}',
            r'{"note": "{\"password\": 12345678}"}': r'{"note": "{\"password\": [redacted]}"}',
            "{'secret': 99999999}": "{'secret': [redacted]}",
        }
        for text, want in cases.items():
            with self.subTest(text=text):
                out = vr.redact(text)
                self.assertEqual(out, want)
                self.assertEqual(vr.redact(out), out)

    def test_numbers_below_the_floor_or_under_other_keys_are_left_alone(self):
        for text in ('{"password": 123}', r'{\"password\": 123}', '{"tokens": 5000}', '{"count": 12345678}', "token: 123"):
            with self.subTest(text=text):
                self.assertEqual(vr.redact(text), text)

    def test_redacted_json_keeps_its_key_quotes_and_colon(self):
        cases = {
            '{"password": "abcd1234"}': '{"password": "[redacted]"}',
            "{'token': 'abcd1234'}": "{'token': '[redacted]'}",
            '{"api_key":"fixture left \\"right\\"","n": 1}': '{"api_key":"[redacted]","n": 1}',
            '{"password": hunter2hunter2}': '{"password": [redacted]}',
            'password = "p4ssw0rd" tail': 'password = "[redacted]" tail',
            'token=""': 'token=""',
        }
        for text, want in cases.items():
            with self.subTest(text=text):
                out = vr.redact(text)
                self.assertEqual(out, want)
                self.assertEqual(vr.redact(out), out)

    def test_bare_words_after_a_quoted_key_and_json_literals(self):
        cases = {
            '{"password": hunter2hunter2}': '{"password": [redacted]}',
            '{"api_key":sk_abc123}': '{"api_key":[redacted]}',
            "{'token': abcd9999}": "{'token': [redacted]}",
            r'{\"password\": hunter2hunter2}': r'{\"password\": [redacted]}',
            '{"password": hunter2hunter2,"n": 1}': '{"password": [redacted],"n": 1}',
            '[{"token": abcd9999}]': '[{"token": [redacted]}]',
            '{"password": true}': '{"password": true}',
            '{"token": false,"n": 1}': '{"token": false,"n": 1}',
            '{"api_key": null}': '{"api_key": null}',
            '{"password": NULL}': '{"password": NULL}',
            '{"password": nullable1}': '{"password": [redacted]}',
            '{"password": abc}': '{"password": abc}',
            '{"name": hunter2hunter2}': '{"name": hunter2hunter2}',
            '{"password": [1,2]}': '{"password": [1,2]}',
        }
        for text, want in cases.items():
            with self.subTest(text=text):
                out = vr.redact(text)
                self.assertEqual(out, want)
                self.assertEqual(vr.redact(out), out)

    def test_private_key_blocks_with_a_begin_marker_but_no_end(self):
        marker = "-----BEGIN PRIVATE KEY-----\n"
        text = marker + "password=hunter2hunter2\n"
        self.assertEqual(vr.redact(text), marker + "password=[redacted]\n")
        two = "a\n-----BEGIN RSA PRIVATE KEY-----\nxx\n-----END RSA PRIVATE KEY-----\nb\n-----BEGIN EC PRIVATE KEY-----\nyy\n-----END EC PRIVATE KEY-----\nc"
        self.assertEqual(vr.redact(two), "a\n[redacted private key]\nb\n[redacted private key]\nc")
        # An unmatched BEGIN before a complete block: the block ends at the first END, as before.
        self.assertEqual(vr.redact(marker + "k\n-----END PRIVATE KEY-----\nz"), "[redacted private key]\nz")

    def test_many_private_key_begin_markers_without_an_end_are_fast(self):
        # A lazy ".*?" regex rescans the rest of the text per BEGIN marker: about 41 s on 20,000.
        text = "-----BEGIN PRIVATE KEY-----\n" * 20000
        t0 = time.monotonic()
        out = vr.redact(text)
        elapsed = time.monotonic() - t0
        self.assertEqual(out, text)
        self.assertLess(elapsed, 10.0, "redact took %.1fs on 20,000 BEGIN markers" % elapsed)
        t0 = time.monotonic()
        out = vr.redact(text + "-----END PRIVATE KEY-----\ntail")
        self.assertEqual(out, "[redacted private key]\ntail")
        self.assertLess(time.monotonic() - t0, 10.0)


class SchedulerQueue(unittest.TestCase):
    """Queued jobs when the configuration changed or a cancel arrives. The scheduler thread is not started."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.ws = os.path.join(self.tmp.name, "ws")
        os.makedirs(self.ws)
        self.marker = os.path.join(self.tmp.name, "ran")
        self.n = 0

    def runner(self, mode="rw", commands=("mark", "old")):
        argv = ["sh", "-c", "echo x >> '%s'" % self.marker]
        r = vr.Runner(vr.Config({"token_sha256": "0" * 64, "state_dir": os.path.join(self.tmp.name, "state"),
                                 "workspaces": {"w": {"path": self.ws, "mode": mode}},
                                 "commands": {c: {"argv": argv, "workspace_write": True, "requires_approval": False} for c in commands}}))
        self.addCleanup(r.store.db.close)
        return r

    def submit(self, r, cmd):
        self.n += 1
        return r.submit({"request_id": "request-%04d" % self.n, "workspace": "w", "tool": "cmd." + cmd})["id"]

    def settle(self, r, jid):
        for _ in range(100):
            if r.job_view(jid)["state"] in vr.TERMINAL and jid not in r.running:
                break
            time.sleep(0.05)
        return r.job_view(jid)["state"]

    def test_job_for_a_removed_command_fails_and_does_not_block_the_queue(self):
        first = self.runner()
        gone, kept = self.submit(first, "old"), self.submit(first, "mark")
        r = self.runner(commands=("mark",))
        r.start_runnable()
        self.assertEqual(self.settle(r, gone), "failed")
        self.assertIn("no longer allows", r.job_view(gone)["error"])
        self.assertEqual(self.settle(r, kept), "completed")

    def test_queued_write_job_is_not_run_once_the_workspace_is_read_only(self):
        jid = self.submit(self.runner(), "mark")
        r = self.runner(mode="ro")
        r.start_runnable()
        self.assertEqual(self.settle(r, jid), "failed")
        self.assertFalse(os.path.exists(self.marker))

    def test_job_cancelled_after_the_scheduler_read_it_is_not_run(self):
        r = self.runner()
        jid = self.submit(r, "mark")
        real = r.store.q

        def cancel_after_read(sql, *a):
            rows = real(sql, *a)
            if "state='queued'" in sql:
                r.finish(jid, "cancelled", error="cancelled before it started")
            return rows

        r.store.q = cancel_after_read
        r.start_runnable()
        r.store.q = real
        self.assertEqual(r.running, {})
        self.assertEqual(r.write_locks, set())
        self.assertFalse(os.path.exists(self.marker))

    def test_cancel_before_the_process_starts_prevents_it(self):
        r = self.runner()
        jid = self.submit(r, "mark")
        h = vr.Job()
        h.cancel.set()
        self.assertIsNone(r.run_command(jid, "mark", self.ws, h))
        self.assertFalse(os.path.exists(self.marker))


class LeftoverProcesses(unittest.TestCase):
    """A command can exit while something it started in the background still holds its output open."""

    def run_argv(self, argv, timeout_s=60):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        r = vr.Runner(vr.Config({"token_sha256": "0" * 64, "state_dir": os.path.join(tmp.name, "state"),
                                 "workspaces": {"w": {"path": tmp.name, "mode": "rw"}},
                                 "commands": {"c": {"argv": argv, "timeout_s": timeout_s, "requires_approval": False}}}))
        self.addCleanup(r.store.db.close)
        jid = r.submit({"request_id": "request-leftover", "workspace": "w", "tool": "cmd.c"})["id"]
        started = time.time()
        r.start_runnable()
        while jid in r.running and time.time() - started < 20:
            time.sleep(0.1)
        return r, jid, time.time() - started

    def test_job_finishes_when_a_background_child_keeps_the_output_open(self):
        r, jid, took = self.run_argv(["sh", "-c", "sleep 40 & echo started"])
        self.assertEqual(r.job_view(jid)["state"], "completed")
        self.assertLess(took, 20)
        self.assertEqual(r.running, {})

    def test_time_limit_applies_to_a_child_that_ignores_the_first_signal(self):
        r, jid, took = self.run_argv(["sh", "-c", "(trap '' TERM; sleep 40) & sleep 40"], timeout_s=1)
        self.assertEqual(r.job_view(jid)["state"], "failed")
        self.assertIn("time limit", r.job_view(jid)["error"])
        self.assertLess(took, 20)


class UrlUserinfoRedactionTests(unittest.TestCase):
    def test_password_in_url_is_redacted(self):
        self.assertEqual(vr.redact("https://bob:pa55word@example.com/x"), "https://bob:[redacted]@example.com/x")
        self.assertEqual(vr.redact("redis://:s3cr3t@10.0.0.1:6379"), "redis://:[redacted]@10.0.0.1:6379")
        self.assertEqual(vr.redact("clone failed for ssh://git:hunter2@host.example/repo.git: denied"),
                         "clone failed for ssh://git:[redacted]@host.example/repo.git: denied")

    def test_urls_without_a_password_are_unchanged(self):
        for s in ("https://bob@example.com/x", "http://host:8080/a@b", "https://h.example/p?mail=a:b@c.d"):
            self.assertEqual(vr.redact(s), s)

    def test_idempotent_and_fast(self):
        once = vr.redact("https://bob:pa55word@example.com/x")
        self.assertEqual(vr.redact(once), once)
        s = "http://" + "a:" * 1_000_000
        t = time.time()
        self.assertEqual(vr.redact(s), s)
        self.assertLess(time.time() - t, 5)


if __name__ == "__main__":
    unittest.main()
