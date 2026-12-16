{{/*
Expand the name of the chart.
*/}}
{{- define "alert-viewer.name" -}}
{{- default .Chart.Name .Values.nameOverride | trunc 63 | trimSuffix "-" }}
{{- end }}

{{/*
Create a default fully qualified app name.
*/}}
{{- define "alert-viewer.fullname" -}}
{{- if .Values.fullnameOverride }}
{{- .Values.fullnameOverride | trunc 63 | trimSuffix "-" }}
{{- else }}
{{- $name := default .Chart.Name .Values.nameOverride }}
{{- if contains $name .Release.Name }}
{{- .Release.Name | trunc 63 | trimSuffix "-" }}
{{- else }}
{{- printf "%s-%s" .Release.Name $name | trunc 63 | trimSuffix "-" }}
{{- end }}
{{- end }}
{{- end }}

{{/*
Create chart name and version as used by the chart label.
*/}}
{{- define "alert-viewer.chart" -}}
{{- printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" | trunc 63 | trimSuffix "-" }}
{{- end }}

{{/*
Target namespace for rendered manifests.
*/}}
{{- define "alert-viewer.namespace" -}}
{{- default .Release.Namespace .Values.namespaceOverride }}
{{- end }}

{{/*
Common labels.
*/}}
{{- define "alert-viewer.labels" -}}
helm.sh/chart: {{ include "alert-viewer.chart" . }}
{{ include "alert-viewer.selectorLabels" . }}
{{- if .Chart.AppVersion }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
{{- end }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end }}

{{/*
Selector labels.
*/}}
{{- define "alert-viewer.selectorLabels" -}}
app.kubernetes.io/name: {{ include "alert-viewer.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
{{- end }}

{{/*
ConfigMap name for sources.yml.
*/}}
{{- define "alert-viewer.configMapName" -}}
{{- if .Values.config.existingConfigMap }}
{{- .Values.config.existingConfigMap }}
{{- else }}
{{- printf "%s-configmap" (include "alert-viewer.fullname" .) | trunc 63 | trimSuffix "-" }}
{{- end }}
{{- end }}

{{/*
Secret name for PostgreSQL credentials (only used in postgres mode).
*/}}
{{- define "alert-viewer.dbSecretName" -}}
{{- if .Values.app.postgres.existingSecret }}
{{- .Values.app.postgres.existingSecret }}
{{- else }}
{{- printf "%s-db-secret" (include "alert-viewer.fullname" .) | trunc 63 | trimSuffix "-" }}
{{- end }}
{{- end }}
