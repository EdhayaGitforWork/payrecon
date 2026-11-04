# ==============================================================================
# Capital One PayRecon Platform: Enterprise AWS Cloud Infrastructure (Terraform)
# Multi-AZ EKS, MSK Kafka, Aurora PostgreSQL (pgvector), ElastiCache, S3/CloudFront
# ==============================================================================

terraform {
  required_version = ">= 1.7.0"
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.50"
    }
  }
  backend "s3" {
    bucket         = "c1-payrecon-tf-state-us-east-1"
    key            = "prod/payrecon/terraform.tfstate"
    region         = "us-east-1"
    dynamodb_table = "c1-payrecon-tf-locks"
    encrypt        = true
  }
}

provider "aws" {
  region = var.aws_region
  default_tags {
    tags = {
      Environment = var.environment
      Platform    = "PayRecon"
      ManagedBy   = "Terraform"
      CostCenter  = "Commercial-Payments-4100"
    }
  }
}

variable "aws_region" {
  default = "us-east-1"
}

variable "environment" {
  default = "production"
}

# ------------------------------------------------------------------------------
# 1. AWS VPC (Multi-AZ with Strict Network Segmentation)
# ------------------------------------------------------------------------------
module "vpc" {
  source  = "terraform-aws-modules/vpc/aws"
  version = "~> 5.8.0"

  name = "payrecon-vpc-${var.environment}"
  cidr = "10.100.0.0/16"

  azs              = ["us-east-1a", "us-east-1b", "us-east-1c"]
  public_subnets   = ["10.100.1.0/24", "10.100.2.0/24", "10.100.3.0/24"]
  private_subnets  = ["10.100.10.0/24", "10.100.11.0/24", "10.100.12.0/24"] # EKS Workloads
  database_subnets = ["10.100.20.0/24", "10.100.21.0/24", "10.100.22.0/24"] # Aurora & Redis & MSK

  enable_nat_gateway     = true
  single_nat_gateway     = false
  one_nat_gateway_per_az = true
  enable_dns_hostnames   = true
}

# ------------------------------------------------------------------------------
# 2. AWS EKS Cluster (Kubernetes 1.30 with Managed Node Groups)
# ------------------------------------------------------------------------------
module "eks" {
  source  = "terraform-aws-modules/eks/aws"
  version = "~> 20.10.0"

  cluster_name    = "payrecon-eks-${var.environment}"
  cluster_version = "1.30"

  vpc_id     = module.vpc.vpc_id
  subnet_ids = module.vpc.private_subnets

  cluster_endpoint_public_access = false # Private cluster compliant with bank policies

  eks_managed_node_groups = {
    compute_nodes = {
      instance_types = ["m6i.2xlarge"]
      min_size       = 6
      max_size       = 30
      desired_size   = 9

      labels = {
        Tier = "microservice-workloads"
      }
    }
  }
}

# ------------------------------------------------------------------------------
# 3. AWS MSK (Managed Streaming for Kafka - KRaft Mode)
# ------------------------------------------------------------------------------
resource "aws_msk_cluster" "payrecon_kafka" {
  cluster_name           = "payrecon-msk-${var.environment}"
  kafka_version          = "3.6.0"
  number_of_broker_nodes = 3

  broker_node_group_info {
    instance_type = "kafka.m5.xlarge"
    client_subnets = module.vpc.database_subnets
    security_groups = [aws_security_group.msk_sg.id]
    storage_info {
      ebs_storage_info {
        volume_size = 1000
      }
    }
  }

  encryption_info {
    encryption_in_transit {
      client_broker = "TLS"
      in_cluster    = true
    }
  }
}

# ------------------------------------------------------------------------------
# 4. AWS Aurora PostgreSQL Serverless v2 (Ledger & pgvector Store)
# ------------------------------------------------------------------------------
resource "aws_rds_cluster" "aurora_postgres" {
  cluster_identifier      = "payrecon-aurora-${var.environment}"
  engine                  = "aurora-postgresql"
  engine_version          = "16.2"
  database_name           = "payrecon_ledger"
  master_username         = "c1_payrecon_admin"
  manage_master_user_password = true
  db_subnet_group_name    = module.vpc.database_subnet_group_name
  vpc_security_group_ids  = [aws_security_group.db_sg.id]
  storage_encrypted       = true
  deletion_protection     = true
  backup_retention_period = 30

  serverlessv2_scaling_configuration {
    min_capacity = 2.0
    max_capacity = 32.0
  }
}

# ------------------------------------------------------------------------------
# 5. AWS ElastiCache for Redis (Idempotency Locks & Velocity Windows)
# ------------------------------------------------------------------------------
resource "aws_elasticache_replication_group" "redis" {
  replication_group_id          = "payrecon-redis-${var.environment}"
  description                   = "PayRecon Idempotency and Fraud Velocity"
  node_type                     = "cache.m6g.large"
  port                          = 6379
  parameter_group_name          = "default.redis7.cluster.on"
  subnet_group_name             = module.vpc.database_subnet_group_name
  security_group_ids            = [aws_security_group.redis_sg.id]
  automatic_failover_enabled    = true
  transit_encryption_enabled    = true
  at_rest_encryption_enabled    = true

  num_node_groups         = 3
  replicas_per_node_group = 1
}

# ------------------------------------------------------------------------------
# 6. S3 & CloudFront (React 18 Dashboard Static Hosting)
# ------------------------------------------------------------------------------
resource "aws_s3_bucket" "dashboard_bucket" {
  bucket = "c1-payrecon-dashboard-${var.environment}"
}

resource "aws_cloudfront_distribution" "dashboard_cdn" {
  enabled             = true
  is_ipv6_enabled     = true
  default_root_object = "index.html"

  origin {
    domain_name              = aws_s3_bucket.dashboard_bucket.bucket_regional_domain_name
    origin_id                = "S3-PayRecon-Dashboard"
    origin_access_control_id = aws_cloudfront_origin_access_control.oac.id
  }

  default_cache_behavior {
    allowed_methods  = ["GET", "HEAD"]
    cached_methods   = ["GET", "HEAD"]
    target_origin_id = "S3-PayRecon-Dashboard"
    viewer_protocol_policy = "redirect-to-https"

    forwarded_values {
      query_string = false
      cookies { forward = "none" }
    }
  }

  viewer_certificate {
    cloudfront_default_certificate = true
  }

  restrictions {
    geo_restriction {
      restriction_type = "whitelist"
      locations        = ["US", "CA"]
    }
  }
}

resource "aws_cloudfront_origin_access_control" "oac" {
  name                              = "payrecon-oac"
  origin_access_control_origin_type = "s3"
  signing_behavior                  = "always"
  signing_protocol                  = "sigv4"
}

# Security Groups
resource "aws_security_group" "msk_sg" {
  name   = "payrecon-msk-sg"
  vpc_id = module.vpc.vpc_id
}

resource "aws_security_group" "db_sg" {
  name   = "payrecon-db-sg"
  vpc_id = module.vpc.vpc_id
}

resource "aws_security_group" "redis_sg" {
  name   = "payrecon-redis-sg"
  vpc_id = module.vpc.vpc_id
}
