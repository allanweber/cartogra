{{- define "log-agent.selectorLabels" -}}
app: log-agent
app.kubernetes.io/name: log-agent
{{- end -}}

{{- define "log-agent.labels" -}}
{{ include "log-agent.selectorLabels" . }}
version: {{ .Values.image.tag | quote }}
environment: {{ .Values.environment }}
team: {{ .Values.team }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
helm.sh/chart: {{ .Chart.Name }}-{{ .Chart.Version }}
{{- end -}}
