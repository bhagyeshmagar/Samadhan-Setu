"""add_complaint_comments

Revision ID: j0d1e2f3a4b5
Revises: i9c0d1e2f3a4
Create Date: 2026-12-01 04:06:00.000000
"""
from alembic import op
import sqlalchemy as sa
from sqlalchemy.dialects import postgresql

revision = 'j0d1e2f3a4b5'
down_revision = 'i9c0d1e2f3a4'
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column(
        'complaints',
        sa.Column('comment_count', sa.Integer(), server_default='0', nullable=False),
    )
    op.create_table(
        'complaint_comments',
        sa.Column('id', postgresql.UUID(as_uuid=True), primary_key=True, nullable=False),
        sa.Column(
            'complaint_id',
            postgresql.UUID(as_uuid=True),
            sa.ForeignKey('complaints.id', ondelete='CASCADE'),
            nullable=False,
        ),
        sa.Column(
            'user_id',
            postgresql.UUID(as_uuid=True),
            sa.ForeignKey('users.id', ondelete='CASCADE'),
            nullable=False,
        ),
        sa.Column('body', sa.Text(), nullable=False),
        sa.Column('created_at', sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
        sa.Column('updated_at', sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
    )
    op.create_index('ix_complaint_comments_complaint_id', 'complaint_comments', ['complaint_id'])
    op.create_index('ix_complaint_comments_user_id', 'complaint_comments', ['user_id'])


def downgrade() -> None:
    op.drop_index('ix_complaint_comments_user_id', table_name='complaint_comments')
    op.drop_index('ix_complaint_comments_complaint_id', table_name='complaint_comments')
    op.drop_table('complaint_comments')
    op.drop_column('complaints', 'comment_count')
