"""add_workflow_enums

Revision ID: i9c0d1e2f3a4
Revises: h8b9c0d1e2f3
Create Date: 2026-12-01 01:43:00.000000
"""
from alembic import op

revision = 'i9c0d1e2f3a4'
down_revision = 'h8b9c0d1e2f3'
branch_labels = None
depends_on = None


def upgrade() -> None:
    with op.get_context().autocommit_block():
        for status in (
            'inspection_assigned',
            'inspection_submitted',
            'inspection_rework',
            'inspection_verified',
            'team_assigned',
            'work_in_progress',
            'resolution_submitted',
            'verification_assigned',
            'verification_submitted',
            'redressal_rework',
        ):
            op.execute(f"ALTER TYPE complaint_status ADD VALUE IF NOT EXISTS '{status}'")

        op.execute("ALTER TYPE media_type ADD VALUE IF NOT EXISTS 'verification_photo'")


def downgrade() -> None:
    pass
