resource "aws_cloudwatch_dashboard" "service" {
  dashboard_name = "${local.name_prefix}-dashboard"
  dashboard_body = jsonencode({
    widgets = [
      {
        type   = "metric"
        x      = 0
        y      = 2
        width  = 8
        height = 6
        properties = {
          title  = "Target 5xx responses"
          region = var.region
          period = 60
          stat   = "Sum"
          metrics = [
            ["AWS/ApplicationELB", "HTTPCode_Target_5XX_Count", "LoadBalancer", data.aws_lb.app.arn_suffix, "TargetGroup", data.aws_lb_target_group.onprem.arn_suffix, { label = "On-premises" }],
            ["AWS/ApplicationELB", "HTTPCode_Target_5XX_Count", "LoadBalancer", data.aws_lb.app.arn_suffix, "TargetGroup", data.aws_lb_target_group.eks.arn_suffix, { label = "EKS" }]
          ]
        }
      },
      {
        type   = "metric"
        x      = 8
        y      = 2
        width  = 8
        height = 6
        properties = {
          title  = "Target response time (p95, seconds)"
          region = var.region
          period = 60
          stat   = "p95"
          metrics = [
            ["AWS/ApplicationELB", "TargetResponseTime", "LoadBalancer", data.aws_lb.app.arn_suffix, "TargetGroup", data.aws_lb_target_group.onprem.arn_suffix, { label = "On-premises" }],
            ["AWS/ApplicationELB", "TargetResponseTime", "LoadBalancer", data.aws_lb.app.arn_suffix, "TargetGroup", data.aws_lb_target_group.eks.arn_suffix, { label = "EKS" }]
          ]
        }
      },
      {
        type   = "metric"
        x      = 16
        y      = 2
        width  = 8
        height = 6
        properties = {
          title  = "Requests routed to targets"
          region = var.region
          period = 60
          stat   = "Sum"
          metrics = [
            ["AWS/ApplicationELB", "RequestCount", "LoadBalancer", data.aws_lb.app.arn_suffix, "TargetGroup", data.aws_lb_target_group.onprem.arn_suffix, { label = "On-premises" }],
            ["AWS/ApplicationELB", "RequestCount", "LoadBalancer", data.aws_lb.app.arn_suffix, "TargetGroup", data.aws_lb_target_group.eks.arn_suffix, { label = "EKS" }]
          ]
        }
      },
      {
        type   = "metric"
        x      = 0
        y      = 8
        width  = 8
        height = 6
        properties = {
          title  = "Load balancer errors"
          region = var.region
          period = 60
          stat   = "Sum"
          metrics = [
            ["AWS/ApplicationELB", "HTTPCode_ELB_4XX_Count", "LoadBalancer", data.aws_lb.app.arn_suffix, { label = "ALB 4xx" }],
            ["AWS/ApplicationELB", "HTTPCode_ELB_5XX_Count", "LoadBalancer", data.aws_lb.app.arn_suffix, { label = "ALB 5xx" }]
          ]
        }
      },
      {
        type   = "alarm"
        x      = 0
        y      = 0
        width  = 24
        height = 2
        properties = {
          title = "Service alarms"
          alarms = [
            local.alb_5xx_alarm_arn,
            local.eks_down_alarm_arn,
            local.onprem_unhealthy_alarm_arn,
            local.failover_lambda_errors_alarm_arn
          ]
        }
      },
      {
        type   = "metric"
        x      = 0
        y      = 14
        width  = 8
        height = 6
        properties = {
          title  = "RDS utilization"
          region = var.region
          period = 60
          metrics = [
            ["AWS/RDS", "CPUUtilization", "DBInstanceIdentifier", data.terraform_remote_state.data.outputs.rds_db_identifier, { stat = "Average", label = "CPU %" }],
            ["AWS/RDS", "DatabaseConnections", "DBInstanceIdentifier", data.terraform_remote_state.data.outputs.rds_db_identifier, { stat = "Maximum", yAxis = "right", label = "Connections" }]
          ]
        }
      },
      {
        type   = "metric"
        x      = 8
        y      = 14
        width  = 8
        height = 6
        properties = {
          title  = "ElastiCache health"
          region = var.region
          period = 60
          metrics = concat(
            [
              for cache_cluster_id in data.aws_elasticache_replication_group.cache.member_clusters :
              ["AWS/ElastiCache", "CPUUtilization", "CacheClusterId", cache_cluster_id, "CacheNodeId", "0001", { stat = "Average", label = "CPU %" }]
            ],
            [
              for cache_cluster_id in data.aws_elasticache_replication_group.cache.member_clusters :
              ["AWS/ElastiCache", "DatabaseMemoryUsagePercentage", "CacheClusterId", cache_cluster_id, "CacheNodeId", "0001", { stat = "Maximum", label = "Memory %" }]
            ],
            [
              for cache_cluster_id in data.aws_elasticache_replication_group.cache.member_clusters :
              ["AWS/ElastiCache", "Evictions", "CacheClusterId", cache_cluster_id, "CacheNodeId", "0001", { stat = "Sum", yAxis = "right", label = "Evictions" }]
            ]
          )
        }
      },
      {
        type   = "metric"
        x      = 16
        y      = 8
        width  = 8
        height = 6
        properties = {
          title  = "EKS scheduler_pending_pods"
          region = var.region
          metrics = [
            ["AWS/EKS", "scheduler_pending_pods", "ClusterName", data.terraform_remote_state.eks.outputs.cluster_name]
          ]
        }
      },
      {
        type   = "metric"
        x      = 8
        y      = 8
        width  = 8
        height = 6
        properties = {
          title  = "Healthy and unhealthy targets"
          region = var.region
          period = 60
          metrics = [
            ["AWS/ApplicationELB", "HealthyHostCount", "LoadBalancer", data.aws_lb.app.arn_suffix, "TargetGroup", data.aws_lb_target_group.eks.arn_suffix, { id = "m1", stat = "Minimum", visible = false }],
            [{ expression = "FILL(m1, 0)", id = "e1", label = "EKS healthy (missing = 0)" }],
            ["AWS/ApplicationELB", "UnHealthyHostCount", "LoadBalancer", data.aws_lb.app.arn_suffix, "TargetGroup", data.aws_lb_target_group.eks.arn_suffix, { stat = "Maximum", label = "EKS unhealthy" }],
            ["AWS/ApplicationELB", "HealthyHostCount", "LoadBalancer", data.aws_lb.app.arn_suffix, "TargetGroup", data.aws_lb_target_group.onprem.arn_suffix, { stat = "Minimum", label = "On-premises healthy" }],
            ["AWS/ApplicationELB", "UnHealthyHostCount", "LoadBalancer", data.aws_lb.app.arn_suffix, "TargetGroup", data.aws_lb_target_group.onprem.arn_suffix, { stat = "Maximum", label = "On-premises unhealthy" }]
          ]
        }
      },
      {
        type   = "metric"
        x      = 0
        y      = 20
        width  = 8
        height = 6
        properties = {
          title  = "DynamoDB click stats"
          region = var.region
          period = 300
          metrics = [
            ["AWS/DynamoDB", "ConsumedReadCapacityUnits", "TableName", data.terraform_remote_state.data.outputs.events_table, { stat = "Sum", label = "Read capacity units" }],
            ["AWS/DynamoDB", "ConsumedWriteCapacityUnits", "TableName", data.terraform_remote_state.data.outputs.events_table, { stat = "Sum", label = "Write capacity units" }],
            ["AWS/DynamoDB", "ThrottledRequests", "TableName", data.terraform_remote_state.data.outputs.events_table, { stat = "Sum", label = "Throttled requests" }]
          ]
        }
      },
      {
        type   = "metric"
        x      = 8
        y      = 20
        width  = 8
        height = 6
        properties = {
          title  = "WireGuard hub health"
          region = var.region
          period = 300
          metrics = [
            ["AWS/EC2", "CPUUtilization", "InstanceId", data.terraform_remote_state.hybrid.outputs.hub_instance_id, { stat = "Average", label = "CPU %" }],
            ["AWS/EC2", "StatusCheckFailed", "InstanceId", data.terraform_remote_state.hybrid.outputs.hub_instance_id, { stat = "Maximum", yAxis = "right", label = "Status check failures" }]
          ]
        }
      },
      {
        type   = "metric"
        x      = 16
        y      = 20
        width  = 8
        height = 6
        properties = {
          title = "CloudFront delivery"
          # CloudFront 지표는 us-east-1 리전에 게시됨
          region = "us-east-1"
          period = 300
          metrics = [
            ["AWS/CloudFront", "Requests", "DistributionId", data.terraform_remote_state.edge.outputs.cloudfront_distribution_id, "Region", "Global", { stat = "Sum", label = "Requests" }],
            ["AWS/CloudFront", "4xxErrorRate", "DistributionId", data.terraform_remote_state.edge.outputs.cloudfront_distribution_id, "Region", "Global", { stat = "Average", yAxis = "right", label = "4xx error rate" }],
            ["AWS/CloudFront", "5xxErrorRate", "DistributionId", data.terraform_remote_state.edge.outputs.cloudfront_distribution_id, "Region", "Global", { stat = "Average", yAxis = "right", label = "5xx error rate" }],
            ["AWS/CloudFront", "CacheHitRate", "DistributionId", data.terraform_remote_state.edge.outputs.cloudfront_distribution_id, "Region", "Global", { stat = "Average", yAxis = "right", label = "Cache hit rate" }]
          ]
        }
      },
      {
        type   = "metric"
        x      = 16
        y      = 14
        width  = 8
        height = 6
        properties = {
          title  = "Lambda operations"
          region = var.region
          period = 300
          metrics = [
            ["AWS/Lambda", "Errors", "FunctionName", "${local.name_prefix}-alb-failover", { stat = "Sum", label = "Failover errors" }],
            ["AWS/Lambda", "Throttles", "FunctionName", "${local.name_prefix}-alb-failover", { stat = "Sum", label = "Failover throttles" }],
            ["AWS/Lambda", "Duration", "FunctionName", "${local.name_prefix}-alb-failover", { stat = "p95", yAxis = "right", label = "Failover p95 duration (ms)" }],
            ["AWS/Lambda", "Errors", "FunctionName", data.terraform_remote_state.hybrid.outputs.slack_lambda_name, { stat = "Sum", label = "Alert-forwarder errors" }],
            ["AWS/Lambda", "Throttles", "FunctionName", data.terraform_remote_state.hybrid.outputs.slack_lambda_name, { stat = "Sum", label = "Alert-forwarder throttles" }],
            ["AWS/Lambda", "Duration", "FunctionName", data.terraform_remote_state.hybrid.outputs.slack_lambda_name, { stat = "p95", yAxis = "right", label = "Alert-forwarder p95 duration (ms)" }]
          ]
        }
      }
    ]
  })
}
