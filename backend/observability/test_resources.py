"""Run with: python -m unittest discover -s observability -p "test_*.py" -v"""

import json
import os
from pathlib import Path
import subprocess
import unittest


ROOT = Path(__file__).resolve().parents[1]


class ResourceConfigTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        env = dict(os.environ, APP_NETWORK="test-only", GRAFANA_ADMIN_PASSWORD="test-only")
        result = subprocess.run(
            ["docker", "compose", "-f", str(ROOT / "docker-compose.observability.yml"),
             "config", "--format", "json"],
            env=env, check=True, capture_output=True, encoding="utf-8",
        )
        cls.config = json.loads(result.stdout)
        cls.services = cls.config["services"]
        cls.prometheus = (ROOT / "observability/prometheus/prometheus.yml").read_text(encoding="utf-8")

    def test_exporters_have_pinned_images_and_resource_limits(self):
        for name in ("node-exporter", "cadvisor"):
            self.assertIn(name, self.services, f"missing exporter: {name}")
            service = self.services[name]
            self.assertNotIn(":latest", service["image"])
            self.assertGreater(int(service["mem_limit"]), 0)
            self.assertFalse(service.get("privileged", False))

    def test_exporters_do_not_publish_ports_or_join_app_network(self):
        for name in ("node-exporter", "cadvisor"):
            self.assertIn(name, self.services)
            service = self.services[name]
            self.assertFalse(service.get("ports"))
            self.assertNotIn("app", service.get("networks", {}))

    def test_node_host_network_listens_only_on_internal_gateway(self):
        self.assertIn("node-exporter", self.services)
        node = self.services["node-exporter"]
        self.assertEqual(node.get("network_mode"), "host")
        self.assertIn("--web.listen-address=172.28.0.1:9100", node["command"])
        self.assertNotIn("--web.listen-address=:9100", node["command"])

    def test_node_reads_host_proc_sys_and_root_read_only(self):
        self.assertIn("node-exporter", self.services)
        node = self.services["node-exporter"]
        self.assertEqual(node["pid"], "host")
        self.assertIn("--path.rootfs=/host/root", node["command"])
        mounts = {v["target"]: v for v in node["volumes"]}
        for target in ("/host/root", "/host/proc", "/host/sys"):
            self.assertTrue(mounts[target]["read_only"])

    def test_cadvisor_exports_only_cpu_memory_and_safe_service_label(self):
        self.assertIn("cadvisor", self.services)
        args = self.services["cadvisor"]["command"]
        for arg in ("--enable_metrics=cpu,memory", "--store_container_labels=false",
                    "--whitelisted_container_labels=com.docker.compose.service",
                    "--housekeeping_interval=15s", "--allow_dynamic_housekeeping=false"):
            self.assertIn(arg, args)
        self.assertFalse(any(arg.startswith("--env_metadata_whitelist=") for arg in args))
        self.assertFalse(any(v["target"] == "/var/run" for v in self.services["cadvisor"]["volumes"]))

    def test_cadvisor_mounts_containerd_socket_for_modern_docker(self):
        self.assertIn("cadvisor", self.services)
        mounts = {v["target"]: v for v in self.services["cadvisor"]["volumes"]}
        self.assertIn("/run/containerd/containerd.sock", mounts)
        self.assertTrue(mounts["/run/containerd/containerd.sock"]["read_only"])

    def test_cadvisor_api_is_isolated_from_grafana_and_alloy(self):
        self.assertEqual(set(self.services["cadvisor"]["networks"]), {"container-metrics"})
        self.assertTrue(self.config["networks"]["container-metrics"]["internal"])
        self.assertIn("container-metrics", self.services["prometheus"]["networks"])
        for name in ("grafana", "alloy", "loki"):
            self.assertNotIn("container-metrics", self.services[name]["networks"])

    def test_prometheus_scrapes_exporters_without_changing_app(self):
        for target in ("app:8889", "172.28.0.1:9100", "cadvisor:8080"):
            self.assertIn(target, self.prometheus)
        self.assertIn("scrape_interval: 15s", self.prometheus)
        self.assertIn("metric_relabel_configs:", self.prometheus)


class ResourceDashboardTest(unittest.TestCase):
    def test_container_names_use_prometheus_native_variable_escaping(self):
        path = ROOT / "observability/grafana/dashboards/host-containers.json"
        dashboard = json.loads(path.read_text(encoding="utf-8"))
        targets = [t["expr"] for p in dashboard["panels"] for t in p.get("targets", [])
                   if "container_" in t["expr"]]
        self.assertTrue(targets)
        for expr in targets:
            self.assertIn('name=~"${container}"', expr)
            self.assertNotIn("${container:regex}", expr)

    def test_dashboard_uses_existing_prometheus_and_explicit_units(self):
        path = ROOT / "observability/grafana/dashboards/host-containers.json"
        self.assertTrue(path.exists(), "missing host/container dashboard")
        dashboard = json.loads(path.read_text(encoding="utf-8"))
        self.assertEqual(dashboard["uid"], "host-containers")
        panels = dashboard["panels"]
        exprs = "\n".join(t["expr"] for p in panels for t in p.get("targets", []))
        for metric in ("node_cpu_seconds_total", "node_memory_MemAvailable_bytes",
                       "node_filesystem_avail_bytes", "node_disk_read_bytes_total",
                       "node_network_receive_bytes_total", "container_cpu_usage_seconds_total",
                       "container_memory_working_set_bytes"):
            self.assertIn(metric, exprs)
        self.assertNotIn('application="playalike"', exprs)
        for panel in panels:
            self.assertEqual(panel["datasource"]["uid"], "prometheus")
        cpu_panel = next(p for p in panels if p["title"] == "컨테이너 CPU 사용량 (코어)")
        self.assertEqual(cpu_panel["fieldConfig"]["defaults"]["unit"], "none")

    def test_container_selector_includes_deleted_containers_in_time_range(self):
        path = ROOT / "observability/grafana/dashboards/host-containers.json"
        self.assertTrue(path.exists(), "missing host/container dashboard")
        dashboard = json.loads(path.read_text(encoding="utf-8"))
        variable = next(v for v in dashboard["templating"]["list"] if v["name"] == "container")
        self.assertIn("query_result", variable["query"]["query"])
        self.assertIn("max_over_time", variable["query"]["query"])
        self.assertIn("${__range_s}s", variable["query"]["query"])
        self.assertEqual(variable["refresh"], 2)
        self.assertTrue(variable["multi"])


if __name__ == "__main__":
    unittest.main()
