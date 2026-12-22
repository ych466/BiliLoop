"""Tests for bililoop.v3-method strategy contract + user-level experiment analysis.
Run: python -X utf8 control-server/tests/test_method_analysis.py
"""
from __future__ import annotations
import sys, time, json, shutil, statistics, math
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent  # bili-rec
sys.path.insert(0, str(HERE))
import test_server as T

def main():
    base = ROOT / 'control-server' / 'build' / ('test-method-' + str(int(time.time())))
    data = base / 'data'; shutil.rmtree(base, ignore_errors=True); data.mkdir(parents=True)
    srv = T.Server(data, T.free_port(), base / 'server.log')
    try:
        srv.start()
        def adm(method, path, body=None): return srv.ok(method, path, body, admin=True)
        method_payload = {
            'explorationMode': 'curious', 'methodId': 'paper-a-v1',
            'methodInstructions': '优先找最近7天发布的跨领域候选；不要连续推荐同一主题。',
            'methodModeSlots': ['exploit', 'adjacent', 'adjacent', 'explore', 'explore'],
            'methodTemperature': 0.7,
        }
        met = adm('PUT', '/v1/admin/strategies/method-a', {
            'version': '1', 'framework': 'bililoop.v3-method', 'label': 'Paper A Method',
            'description': 'local test of method contract', 'payload': method_payload,
            'minAppVersion': '1.19.7', 'requiredCapabilities': ['strategy-method.v1'],
            'status': 'published',
        })
        assert met['created'] is True
        met_s = met['strategy']; assert len(met_s['payloadHash']) == 64

        def bad(body, expected=400):
            st, r = srv.call('PUT', '/v1/admin/strategies/method-bad', body, admin=True)
            assert st == expected, (st, r)
            return r['error']
        base_body = {'version': '1', 'framework': 'bililoop.v3-method', 'label': 'bad', 'payload': dict(method_payload),
                     'minAppVersion': '1.19.7', 'requiredCapabilities': ['strategy-method.v1']}
        assert 'requiredCapabilities' in bad({**base_body, 'requiredCapabilities': []})
        p = dict(method_payload); p.pop('methodId')
        assert 'methodId' in bad({**base_body, 'payload': p})
        p = dict(method_payload); p['methodInstructions'] = 'x' * 2001
        assert 'methodInstructions' in bad({**base_body, 'payload': p})
        p = dict(method_payload); p['methodModeSlots'] = ['explore', 'explore']
        assert 'methodModeSlots' in bad({**base_body, 'payload': p})
        p = dict(method_payload); p['methodTemperature'] = 2.0
        assert 'methodTemperature' in bad({**base_body, 'payload': p})
        p = dict(method_payload); p['mysteryKnob'] = 1
        assert 'does not allow' in bad({**base_body, 'payload': p})
        # v2 settings also reject unknown fields now, rather than silently counting exposure.
        err = bad({'version': '1', 'framework': 'bililoop.v2-settings', 'label': 'bad v2',
                   'payload': {'explorationMode': 'curious', 'mysteryKnob': 1},
                   'requiredCapabilities': ['strategy-settings.v1']})
        assert 'does not allow' in err
        print('PASS v3-method publish validation + fail-closed v2 unknown fields')

        v3b = dict(method_payload); v3b.update({'methodId': 'paper-b-v1', 'methodInstructions': 'control method',
                                                'methodModeSlots': ['exploit', 'exploit', 'adjacent', 'explore', 'probe'],
                                                'methodTemperature': 0.5})
        adm('PUT', '/v1/admin/strategies/method-b', {
            'version': '1', 'framework': 'bililoop.v3-method', 'label': 'Paper B Control',
            'payload': v3b, 'minAppVersion': '1.19.7', 'requiredCapabilities': ['strategy-method.v1'],
        })
        exp = adm('POST', '/v1/admin/experiments', {
            'name': 'LOCAL TEST — v3 method + analysis', 'mode': 'between_user', 'status': 'running',
            'allocationBps': 10000,
            'eligibility': {'platforms': ['android'], 'minAppVersion': '1.19.7', 'requiredCapabilities': ['strategy-method.v1']},
            'arms': [{'strategyId': 'method-a', 'strategyVersion': '1', 'label': 'A', 'weightBps': 5000},
                     {'strategyId': 'method-b', 'strategyVersion': '1', 'label': 'B', 'weightBps': 5000}],
        })['experiment']
        eid = exp['id']; arm_by_strategy = {a['strategyId']: a['armId'] for a in exp['arms']}

        N = 80; users = []; by_arm = {}
        for i in range(N):
            u = srv.ok('POST', '/v1/client/enroll', {
                'appVersion': '1.19.7', 'platform': 'android', 'consentVersion': '2026-12-22.1',
                'frameworks': ['bililoop.v2-settings', 'bililoop.v3-method'],
                'capabilities': ['strategy-settings.v1', 'strategy-method.v1', 'consent.v1'],
                'modelFamily': 'deepseek-chat',
            }); tok = u['clientToken']; uid = u['userId']
            s = srv.ok('POST', '/v1/client/sync', {
                'appVersion': '1.19.7', 'platform': 'android', 'modelFamily': 'deepseek-chat',
                'frameworks': ['bililoop.v2-settings', 'bililoop.v3-method'],
                'capabilities': ['strategy-settings.v1', 'strategy-method.v1', 'consent.v1'], 'experimentOptIn': True,
            }, token=tok)
            a = s['assignment']; assert a and a['strategy']['framework'] == 'bililoop.v3-method'
            assert a['strategy']['payload']['methodId'] in ('paper-a-v1', 'paper-b-v1')
            by_arm.setdefault(a['armId'], []).append((uid, tok))
            users.append((uid, tok, a['armId']))
        assert len(by_arm) == 2
        # A = control (method-a), B = treatment (method-b). Give A outcome mean 2, B mean 3;
        # include per-user variance and multiple rounds for half the users.
        for i, (uid, tok, aid) in enumerate(users):
            is_b = aid == arm_by_strategy['method-b']; outcome = (2 if is_b else 1) + (i % 3)
            srv.ok('POST', '/v1/metrics', {'eventId': f'm:{uid}:exposure', 'appVersion': '1.19.7', 'experimentId': eid,
                'armId': aid, 'kind': 'exposure', 'seq': 1, 'clientTime': 1000 + i, 'data': {'manifestRevision': 1}}, token=tok)
            rounds = 1 + (i % 2)
            for r in range(rounds):
                srv.ok('POST', '/v1/metrics', {'eventId': f'm:{uid}:round:{r}', 'appVersion': '1.19.7', 'experimentId': eid,
                    'armId': aid, 'kind': 'round', 'seq': 2 + r, 'clientTime': 2000 + i * 10 + r,
                    'data': {'roundId': f'r{r+1}', 'itemsShown': 5, 'likeCount': outcome, 'completed': True}}, token=tok)
        # Expected per-user outcomes from the generated data.
        exp_out = {}
        for aid in by_arm:
            vals = []
            for idx, (uid, tok, a2) in enumerate(users):
                if a2 != aid: continue
                vals.append((2 if aid == arm_by_strategy['method-b'] else 1) + (idx % 3))
            exp_out[aid] = vals
        ana = adm('GET', f'/v1/admin/experiments/{eid}/analysis?bootstrap=500&permutations=1000')
        assert ana['unitOfAnalysis'] == 'user' and ana['primaryMetric'] == 'likesPerCompletedRound'
        assert len(ana['arms']) == 2 and len(ana['comparisons']) == 1
        ctrl = arm_by_strategy['method-a']; treat = arm_by_strategy['method-b']
        assert ana['controlArmId'] == ctrl
        arms_out = {a['armId']: a for a in ana['arms']}
        for aid, vals in exp_out.items():
            assert arms_out[aid]['evaluableUsers'] == len(vals)
            assert abs(arms_out[aid]['perUserMetricMean'] - statistics.mean(vals)) < 1e-9
            assert abs(arms_out[aid]['perUserMetricSD'] - statistics.stdev(vals)) < 1e-9
        comp = ana['comparisons'][0]
        assert comp['armId'] == treat and comp['controlArmId'] == ctrl
        assert abs(comp['difference'] - (statistics.mean(exp_out[treat]) - statistics.mean(exp_out[ctrl]))) < 1e-9
        assert comp['ci95'] and comp['ci95'][0] > 0 and comp['ci95'][1] > 0
        assert comp['permutationPValue'] is not None and comp['permutationPValue'] < 0.05
        assert ana['srm']['alert'] is False and 0 <= ana['srm']['pValue'] <= 1
        print('PASS user-level analysis: means', arms_out[ctrl]['perUserMetricMean'], arms_out[treat]['perUserMetricMean'],
              'diff', comp['difference'], 'CI', comp['ci95'], 'perm p', comp['permutationPValue'], 'SRM p', ana['srm']['pValue'])
        # Deterministic repeat.
        ana2 = adm('GET', f'/v1/admin/experiments/{eid}/analysis?bootstrap=500&permutations=1000')
        assert ana2['comparisons'] == ana['comparisons'] and ana2['srm'] == ana['srm']
        # Reversed control flips the sign.
        rev = adm('GET', f'/v1/admin/experiments/{eid}/analysis?control={treat}&bootstrap=200&permutations=200')
        assert abs(rev['comparisons'][0]['difference'] + comp['difference']) < 1e-9
        st, e = srv.call('GET', f'/v1/admin/experiments/{eid}/analysis?control=arm_nope', admin=True); assert st == 400
        print('PASS analysis deterministic, control reversible, bad control rejected')

        # Known chi-square tail check: 3.841458820694124 at df=1 -> ~0.05.
        sys.path.insert(0, str(ROOT / 'control-server'))
        import server as S
        assert abs(S.chi_square_sf(3.841458820694124, 1) - 0.05) < 0.0001
        print('ALL METHOD + ANALYSIS TESTS PASS')
    finally:
        srv.stop()

if __name__ == '__main__':
    main()
