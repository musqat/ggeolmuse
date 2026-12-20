package main

import (
	"fmt"
	"io"
	"net"
	"slices"

	corev1 "k8s.io/api/core/v1"
	networkingv1 "k8s.io/api/networking/v1"
	"k8s.io/apimachinery/pkg/util/intstr"
)

// business 서비스가 클러스터 밖(ipBlock)으로 여는 포트(모두 RDS 5432, 시세 · OpenAI 443, 메일 587)
var externalPorts = map[string][]int{
	"market-data-service": {443, 5432},
	"chat-service":        {443, 5432},
	"user-service":        {587, 5432},
	"trade-service":       {5432},
	"backtest-service":    {5432},
}

// 트레이스를 받는 Tempo 의 네임스페이스 라벨과 OTLP HTTP 포트
var tempoNamespace = map[string]string{"name": "monitoring"}

const tempoPort = 4318

// 노드 IAM 역할을 내주는 인스턴스 메타데이터 주소
var metadataIP = net.ParseIP("169.254.169.254")

// 파드를 고르는 Egress 정책들로 본 밖으로 나가는 길
type egressView struct {
	selected     bool  // Egress 정책이 하나라도 고름(없으면 밖으로 모두 열림)
	ports        []int // 밖으로 여는 포트(오름차순, 겹침 없음)
	allPorts     bool  // 밖으로 포트를 가리지 않는 규칙이 있음
	metadataOpen bool  // 밖으로 여는 규칙이 인스턴스 메타데이터를 빼지 않음
	tempo        bool  // Tempo 의 OTLP HTTP 포트로 나가는 규칙이 있음
}

// business 서비스마다 Egress 정책이 있고, 밖으로 여는 포트가 표와 같고, 인스턴스 메타데이터를 빼는지
func checkEgress(policies []networkingv1.NetworkPolicy, business []workload, w io.Writer) (int, error) {
	code := 0
	for _, wl := range business {
		view, err := external(policies, wl.labels)
		if err != nil {
			return 1, err
		}
		want := externalPorts[wl.name]
		switch {
		case !view.selected:
			fmt.Fprintf(w, "FAIL  %s · Egress 정책 없음(밖으로 모두 열림)\n", wl.name)
			code = 1
		case view.allPorts:
			fmt.Fprintf(w, "FAIL  %s · 밖으로 모든 포트 열림\n", wl.name)
			code = 1
		case view.metadataOpen:
			fmt.Fprintf(w, "FAIL  %s · 인스턴스 메타데이터로 열림\n", wl.name)
			code = 1
		case !slices.Equal(view.ports, want):
			fmt.Fprintf(w, "FAIL  %s · 밖으로 %v 열림(표 %v)\n", wl.name, view.ports, want)
			code = 1
		case !view.tempo:
			fmt.Fprintf(w, "FAIL  %s · 트레이스를 보내는 monitoring %d 막힘\n", wl.name, tempoPort)
			code = 1
		default:
			fmt.Fprintf(w, "ok    %s 밖으로 %v\n", wl.name, view.ports)
		}
	}
	return code, nil
}

// 파드를 고르는 Egress 정책에서 밖(ipBlock 이나 목적지를 비운 규칙)으로 나가는 포트를 모음
func external(policies []networkingv1.NetworkPolicy, pod map[string]string) (egressView, error) {
	var view egressView
	for _, np := range policies {
		if !hasEgress(np) {
			continue
		}
		ok, err := selects(&np.Spec.PodSelector, pod)
		if err != nil {
			return view, err
		}
		if !ok {
			continue
		}
		view.selected = true
		for _, rule := range np.Spec.Egress {
			tempo, err := reachesTempo(rule)
			if err != nil {
				return view, err
			}
			view.tempo = view.tempo || tempo
			outside, metadata := reachesOutside(rule.To)
			if !outside {
				continue
			}
			view.metadataOpen = view.metadataOpen || metadata
			if len(rule.Ports) == 0 {
				view.allPorts = true
			}
			for _, p := range rule.Ports {
				if p.Port == nil || p.Port.Type == intstr.String || p.EndPort != nil {
					view.allPorts = true
					continue
				}
				if !slices.Contains(view.ports, p.Port.IntValue()) {
					view.ports = append(view.ports, p.Port.IntValue())
				}
			}
		}
	}
	slices.Sort(view.ports)
	return view, nil
}

// 목적지가 밖인지(ipBlock 이 있거나 목적지를 비움)와 그 길이 인스턴스 메타데이터를 빼지 않는지
func reachesOutside(to []networkingv1.NetworkPolicyPeer) (bool, bool) {
	if len(to) == 0 {
		return true, true
	}
	outside, metadata := false, false
	for _, peer := range to {
		if peer.IPBlock == nil {
			continue
		}
		outside = true
		if containsIP(peer.IPBlock.CIDR, metadataIP) && !exceptsIP(peer.IPBlock.Except, metadataIP) {
			metadata = true
		}
	}
	return outside, metadata
}

// 규칙이 Tempo 네임스페이스(또는 모든 목적지)의 TCP OTLP HTTP 포트로 나가는 길을 여는지
func reachesTempo(rule networkingv1.NetworkPolicyEgressRule) (bool, error) {
	peer := len(rule.To) == 0
	for _, p := range rule.To {
		if p.NamespaceSelector == nil {
			continue
		}
		ok, err := selects(p.NamespaceSelector, tempoNamespace)
		if err != nil {
			return false, err
		}
		peer = peer || ok
	}
	if !peer {
		return false, nil
	}
	return len(rule.Ports) == 0 || slices.ContainsFunc(rule.Ports, opensTempoPort), nil
}

// 포트 하나가 TCP 로 Tempo 의 OTLP HTTP 포트를 여는지(포트를 비우면 모든 포트, endPort 면 구간)
func opensTempoPort(p networkingv1.NetworkPolicyPort) bool {
	if p.Protocol != nil && *p.Protocol != corev1.ProtocolTCP {
		return false
	}
	if p.Port == nil {
		return true
	}
	if p.Port.Type == intstr.String {
		return false
	}
	end := p.Port.IntValue()
	if p.EndPort != nil {
		end = int(*p.EndPort)
	}
	return p.Port.IntValue() <= tempoPort && tempoPort <= end
}

// Egress 를 다루는 정책(policyTypes 를 비우면 egress 규칙이 있을 때만)
func hasEgress(np networkingv1.NetworkPolicy) bool {
	if len(np.Spec.PolicyTypes) == 0 {
		return len(np.Spec.Egress) > 0
	}
	return slices.Contains(np.Spec.PolicyTypes, networkingv1.PolicyTypeEgress)
}

func containsIP(cidr string, ip net.IP) bool {
	_, block, err := net.ParseCIDR(cidr)
	return err == nil && block.Contains(ip)
}

func exceptsIP(except []string, ip net.IP) bool {
	for _, cidr := range except {
		if containsIP(cidr, ip) {
			return true
		}
	}
	return false
}
